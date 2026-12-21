package com.doctrace.rag.qa.rag;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.common.exception.ForbiddenException;
import com.doctrace.rag.common.exception.UnauthorizedException;
import com.doctrace.rag.engine.elasticsearch.ElasticsearchChunkIndexService.KeywordHit;
import com.doctrace.rag.engine.pgvector.PgVectorRetrievalAdapter.VectorHit;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** 共享的只有通道容量限制。每个请求独立维护截止时间和结果，不在工作线程内操作候选集合。 */
@Slf4j
@Component
public class RetrievalChannels {
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Channel vector;
    private final Channel keyword;
    private final long budget;
    private final boolean parallel;

    public RetrievalChannels(@Value("${retrieval.vector.max-concurrency:8}") int vectorLimit,
                             @Value("${retrieval.keyword.max-concurrency:16}") int keywordLimit,
                             @Value("${retrieval.vector.timeout-ms:5000}") long vectorTimeout,
                             @Value("${retrieval.keyword.timeout-ms:3000}") long keywordTimeout,
                             @Value("${retrieval.total-timeout-ms:6000}") long totalTimeout,
                             @Value("${retrieval.parallel.enabled:true}") boolean parallel) {
        if (Math.min(vectorLimit, keywordLimit) < 1 || Math.min(Math.min(vectorTimeout, keywordTimeout), totalTimeout) < 1) {
            throw new BusinessException("检索并发数和超时必须为正数");
        }
        vector = new Channel("VECTOR", new Semaphore(vectorLimit), vectorTimeout);
        keyword = new Channel("KEYWORD", new Semaphore(keywordLimit), keywordTimeout);
        budget = TimeUnit.MILLISECONDS.toNanos(totalTimeout);
        this.parallel = parallel;
    }

    @PreDestroy
    void close() {
        executor.shutdownNow();
    }

    enum Status { SUCCESS, EMPTY, FAILED, TIMEOUT }

    private record Channel(String name, Semaphore permits, long timeoutMs) {}

    record Result<T>(Status status, List<T> hits, String errorCode) {
        boolean usable() {
            return status == Status.SUCCESS || status == Status.EMPTY;
        }
    }

    record Pair(Result<VectorHit> vector, Result<KeywordHit> keyword) {}

    /** 每次混合检索独立创建，只由发起检索的线程顺序调用。 */
    final class Request {
        private final long deadline = System.nanoTime() + budget;
        private final Long groupId;
        private boolean vectorDenied;
        private boolean keywordDenied;

        private Request(Long groupId) {
            this.groupId = groupId;
        }

        Pair search(Supplier<List<VectorHit>> vectors, Supplier<List<KeywordHit>> keywords) {
            var v = submit(vector, groupId, deadline, vectorDenied, vectors);
            if (!parallel) await(v);
            var k = submit(keyword, groupId, deadline, keywordDenied, keywords);
            try {
                var pair = new Pair(await(v), await(k));
                // 每个通道独立记住上游认证失败，后续子查询不再使用同一个失效凭据。
                vectorDenied = "UPSTREAM_AUTH".equals(pair.vector.errorCode);
                keywordDenied = "UPSTREAM_AUTH".equals(pair.keyword.errorCode);
                return pair;
            } finally {
                // 请求线程中断或发现越权时，另一条通道也不再需要继续工作。
                v.cancel(true);
                k.cancel(true);
            }
        }
    }

    Request begin(Long groupId) {
        return new Request(groupId);
    }

    private <T> Result<T> await(CompletableFuture<Result<T>> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new BusinessException("检索已中断", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException ex) throw ex;
            if (e.getCause() instanceof Error error) throw error;
            throw new BusinessException("检索任务异常", e.getCause());
        }
    }

    private <T> CompletableFuture<Result<T>> submit(Channel channel, Long groupId, long deadline,
                                                     boolean denied, Supplier<List<T>> call) {
        if (denied) {
            return CompletableFuture.completedFuture(new Result<>(Status.FAILED, List.of(), "UPSTREAM_AUTH"));
        }
        long start = System.nanoTime();
        long remaining = Math.min(deadline - start, TimeUnit.MILLISECONDS.toNanos(channel.timeoutMs()));
        var result = new CompletableFuture<Result<T>>();
        if (remaining <= 0) {
            return CompletableFuture.completedFuture(new Result<>(Status.TIMEOUT, List.of(), "BUDGET_EXHAUSTED"));
        }
        Future<?> worker = executor.submit(() -> {
            try {
                // 先释放并发名额，再唤醒发起线程，避免紧接着的子查询误判通道繁忙。
                Result<T> outcome = invoke(channel, call, result);
                if (outcome != null) result.complete(outcome);
            } catch (RuntimeException | Error fatal) {
                result.completeExceptionally(fatal);
            }
        });
        // 仅让 Future 超时不会中断实际的 HTTP 或数据库操作，需要同时取消执行任务。
        result.whenComplete((value, failure) -> {
            if (result.isCancelled() || (value != null && value.status == Status.TIMEOUT)) worker.cancel(true);
            if (value == null) return;
            var event = value.usable() ? log.atInfo() : log.atWarn();
            event.log("检索通道 groupId={} channel={} status={} hits={} error={} elapsedMs={}",
                    groupId, channel.name, value.status, value.hits.size(), value.errorCode,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        });
        return result.completeOnTimeout(new Result<>(Status.TIMEOUT, List.of(), "DEADLINE"),
                Math.max(0, remaining - (System.nanoTime() - start)), TimeUnit.NANOSECONDS);
    }

    private <T> Result<T> invoke(Channel channel, Supplier<List<T>> call, CompletableFuture<Result<T>> pending) {
        if (!channel.permits.tryAcquire()) return new Result<>(Status.FAILED, List.of(), "BUSY");
        try {
            if (pending.isDone()) return null;
            List<T> hits = List.copyOf(call.get());
            return new Result<>(hits.isEmpty() ? Status.EMPTY : Status.SUCCESS, hits, null);
        } catch (RuntimeException ex) {
            return classifyFailure(ex);
        } finally {
            // 即使上层已超时返回，也只在实际 I/O 结束后释放名额，防止慢请求无限堆积。
            channel.permits.release();
        }
    }

    private <T> Result<T> classifyFailure(RuntimeException ex) {
        boolean timeout = false;
        boolean denied = false;
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            // 业务侧的权限错误必须终止整次检索，外部服务的凭据错误才允许单路降级。
            if (cause instanceof ForbiddenException forbidden) throw forbidden;
            if (cause instanceof UnauthorizedException unauthorized) throw unauthorized;
            if (cause instanceof SecurityException security) throw security;
            timeout |= cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException
                    || cause instanceof TimeoutException || cause instanceof java.sql.SQLTimeoutException;
            String message = cause.getMessage();
            denied |= message != null && (message.contains("invalid_api_key") || message.startsWith("HTTP 401")
                    || message.startsWith("HTTP 403"));
            if (cause instanceof org.springframework.web.client.RestClientResponseException http) {
                denied |= http.getStatusCode().value() == 401 || http.getStatusCode().value() == 403;
            }
        }
        // 上游异常正文可能含原始请求与凭据，只向外传递错误类别。
        return new Result<>(timeout ? Status.TIMEOUT : Status.FAILED, List.of(),
                denied ? "UPSTREAM_AUTH" : ex.getClass().getSimpleName());
    }
}
