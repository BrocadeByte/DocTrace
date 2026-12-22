# MinIO 社区版改为源码分发。固定官方发布标签，不依赖宿主机的私有镜像。
FROM golang:1.25-bookworm AS builder
# 通过国内 Go 模块代理下载依赖，避免等待其他代理超时。
ENV GOPROXY="https://goproxy.cn"
# 限制编译并发，减小虚拟机的峰值内存占用。
RUN CGO_ENABLED=0 GOMAXPROCS=2 go install -p 2 -ldflags="-s -w" github.com/minio/minio@RELEASE.2025-10-15T17-29-55Z

FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates curl \
    && rm -rf /var/lib/apt/lists/*
COPY --from=builder /go/bin/minio /usr/local/bin/minio
RUN minio --version
EXPOSE 9000 9001
ENTRYPOINT ["/usr/local/bin/minio"]
CMD ["server", "/data"]
