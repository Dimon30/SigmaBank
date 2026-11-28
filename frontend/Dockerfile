# syntax=docker/dockerfile:1.7
# Один этап установки зависимостей на оба приложения (pnpm workspace, lock-файл обязателен).

FROM node:24-bookworm-slim AS deps
RUN corepack enable
WORKDIR /repo
COPY package.json pnpm-workspace.yaml pnpm-lock.yaml .npmrc tsconfig.base.json ./
COPY shared/package.json shared/
COPY client-web/package.json client-web/
COPY bank-web/package.json bank-web/
RUN --mount=type=cache,id=pnpm-store,target=/root/.local/share/pnpm/store \
    pnpm install --frozen-lockfile

FROM deps AS sources
COPY shared shared
COPY client-web client-web
COPY bank-web bank-web

FROM sources AS build-client-web
ARG METRICS_SOURCEMAP=false
ARG METRICS_REPORT_ALL=false
ENV METRICS_SOURCEMAP=$METRICS_SOURCEMAP
ENV VITE_METRICS_REPORT_ALL=$METRICS_REPORT_ALL
RUN pnpm --filter client-web build

FROM sources AS build-bank-web
ARG METRICS_SOURCEMAP=false
ARG METRICS_REPORT_ALL=false
ENV METRICS_SOURCEMAP=$METRICS_SOURCEMAP
ENV VITE_METRICS_REPORT_ALL=$METRICS_REPORT_ALL
RUN pnpm --filter bank-web build

FROM nginxinc/nginx-unprivileged:1.30-alpine AS web-base
ENV API_UPSTREAM=api:8080
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=10s --retries=6 \
  CMD wget -qO- http://127.0.0.1:8080/healthz || exit 1

FROM web-base AS client-web
COPY --from=build-client-web /repo/client-web/dist /usr/share/nginx/html

FROM web-base AS bank-web
COPY --from=build-bank-web /repo/bank-web/dist /usr/share/nginx/html

FROM web-base AS edge
COPY nginx/scalable.conf /etc/nginx/nginx.conf
HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=10 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health || exit 1
