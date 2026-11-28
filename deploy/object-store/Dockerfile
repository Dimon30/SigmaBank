# syntax=docker/dockerfile:1.7
# Build from a pinned upstream release instead of relying on an independently published storage image.
FROM nginxinc/nginx-unprivileged:1.30-alpine
USER root
ARG TARGETARCH
ADD https://github.com/seaweedfs/seaweedfs/releases/download/4.55/linux_${TARGETARCH}.tar.gz /tmp/seaweedfs.tar.gz
RUN case "$TARGETARCH" in \
      arm64) checksum=ced87c09a2a5e87c7c94fd25e36c421670b97fded064026738a69f13ee8c7b96 ;; \
      amd64) checksum=f156c609eeaf9e5fcfeea33fd70411222005f83760aa95893c9d58eff006b45c ;; \
      *) exit 1 ;; \
    esac \
 && echo "$checksum  /tmp/seaweedfs.tar.gz" | sha256sum -c - \
 && tar -xzf /tmp/seaweedfs.tar.gz -C /usr/local/bin weed \
 && rm /tmp/seaweedfs.tar.gz \
 && mkdir -p /data && chown 101:101 /data
USER 101
ENTRYPOINT ["/usr/local/bin/weed"]
CMD ["mini", "-dir=/data", "-s3.port=9000"]
