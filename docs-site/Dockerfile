# syntax=docker/dockerfile:1.7
FROM node:24-bookworm-slim AS build
RUN corepack enable
WORKDIR /repo/docs-site
COPY docs-site/package.json docs-site/pnpm-lock.yaml ./
RUN --mount=type=cache,id=docs-pnpm-store,target=/root/.local/share/pnpm/store \
    pnpm install --frozen-lockfile
# The sync script validates repository links as well as copying docs and images.
COPY . /repo
ARG DOCS_PUBLIC_IP=127.0.0.1
RUN case "$DOCS_PUBLIC_IP" in *:*) DOCS_PUBLIC_IP="[$DOCS_PUBLIC_IP]" ;; esac; \
    DOCS_URL="https://${DOCS_PUBLIC_IP}:8448" pnpm build

FROM nginxinc/nginx-unprivileged:1.30-alpine
COPY docs-site/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /repo/docs-site/build /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=10s --retries=6 \
    CMD wget -qO- http://127.0.0.1:8080/healthz || exit 1
