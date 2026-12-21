package com.doctrace.rag.qa.rag;

import com.doctrace.rag.common.exception.ForbiddenException;
import com.doctrace.rag.engine.pgvector.PgVectorRetrievalAdapter.VectorHit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetrievalChannelsTest {

    private RetrievalChannels channels = new RetrievalChannels(2, 2, 3000, 3000, 4000, true);

    @AfterEach
    void shutdown() {
        channels.close();
    }

    @Test
    @DisplayName("两个群组并发请求，四个任务同时到达且结果不串组")
    void independentRequests() throws Exception {
        var barrier = new CountDownLatch(4);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> search(1L, barrier));
            var b = pool.submit(() -> search(2L, barrier));
            assertThat(a.get().vector().hits().getFirst().documentId()).isEqualTo(1L);
            assertThat(b.get().vector().hits().getFirst().documentId()).isEqualTo(2L);
        }
    }

    private RetrievalChannels.Pair search(Long id, CountDownLatch barrier) {
        return channels.begin(id).search(() -> {
            arrive(barrier);
            return List.of(new VectorHit(id, id, 0, "内容", 0.9));
        }, () -> {
            arrive(barrier);
            return List.of();
        });
    }

    private void arrive(CountDownLatch barrier) {
        barrier.countDown();
        try {
            assertThat(barrier.await(2, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException ex) {
            throw new AssertionError(ex);
        }
    }

    @Test
    @DisplayName("单路超时会中断工作线程，未退出前保留名额，另一通道仍能检索")
    void timeoutAndConcurrencyLimit() throws Exception {
        channels.close();
        channels = new RetrievalChannels(1, 1, 300, 1000, 1500, true);
        var interrupted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            var first = channels.begin(1L).search(() -> {
                try {
                    release.await();
                } catch (InterruptedException ex) {
                    interrupted.countDown();
                    // 模拟无法立即结束的慢 I/O。
                    try {
                        release.await(3, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
                return List.of();
            }, List::of);
            assertThat(first.vector().status()).isEqualTo(RetrievalChannels.Status.TIMEOUT);
            assertThat(first.keyword().usable()).isTrue();
            assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
            var another = channels.begin(2L).search(List::of, List::of);
            assertThat(another.vector().errorCode()).isEqualTo("BUSY");
            assertThat(another.keyword().usable()).isTrue();
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("串行模式下两个通道和后续子查询共享同一截止时间")
    void sharedDeadline() {
        channels.close();
        channels = new RetrievalChannels(1, 1, 3000, 3000, 150, false);
        var request = channels.begin(1L);
        var first = request.search(() -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return List.of();
        }, () -> { throw new AssertionError("预算耗尽后不能启动任务"); });
        assertThat(first.vector().status()).isEqualTo(RetrievalChannels.Status.TIMEOUT);
        assertThat(first.keyword().errorCode()).isEqualTo("BUDGET_EXHAUSTED");
        assertThat(request.search(List::of, List::of).vector().errorCode()).isEqualTo("BUDGET_EXHAUSTED");
    }

    @Test
    @DisplayName("跨群组权限异常不允许降级")
    void forbiddenStopsBothChannels() {
        assertThatThrownBy(() -> channels.begin(1L).search(List::of, () -> {
            throw new IllegalStateException(new ForbiddenException("跨群组"));
        })).isInstanceOf(ForbiddenException.class);
    }
}
