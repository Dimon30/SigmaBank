# syntax=docker/dockerfile:1.7
# Один сборщик на оба сервиса: зависимости скачиваются один раз.

FROM gradle:9.5.1-jdk21 AS build
WORKDIR /workspace
ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Dorg.gradle.vfs.watch=false"

# Сначала только описание сборки и lock-файлы — слой с зависимостями кэшируется
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/libs.versions.toml gradle/libs.versions.toml
COPY fns-common/build.gradle.kts fns-common/gradle.lockfile fns-common/
COPY api/build.gradle.kts api/gradle.lockfile api/
COPY integration-mocks/build.gradle.kts integration-mocks/gradle.lockfile integration-mocks/
RUN --mount=type=cache,target=/home/gradle/.gradle/caches \
    gradle :api:dependencies :integration-mocks:dependencies --configuration runtimeClasspath -q > /dev/null

COPY fns-common/src fns-common/src
COPY api/src api/src
COPY integration-mocks/src integration-mocks/src
# Тесты требуют Docker (Testcontainers) и запускаются в CI, а не внутри сборки образа
RUN --mount=type=cache,target=/home/gradle/.gradle/caches \
    gradle :api:bootJar :integration-mocks:bootJar -x test --console=plain

FROM eclipse-temurin:21-jre-noble AS runtime-base
RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system app && useradd --system --gid app --home /app app
WORKDIR /app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8"

FROM runtime-base AS integration-mocks
USER root
RUN mkdir -p /data/operations && chown app:app /data/operations
ENV MOCKS_OPERATIONS_DIR=/data/operations
COPY --from=build /workspace/integration-mocks/build/libs/integration-mocks.jar /app/app.jar
USER app
EXPOSE 8090
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=10 \
  CMD curl -fsS http://localhost:8090/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM runtime-base AS api
# Tesseract (Apache-2.0) с русским языком — распознавание сканов документов
USER root
RUN apt-get update \
 && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-rus \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /data/documents/.tmp /data/keys && chown -R app:app /data/documents /data/keys
COPY --from=build /workspace/api/build/libs/api.jar /app/app.jar
USER app
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=12 \
  CMD test "$(curl -sS -o /dev/null -w '%{http_code}' -H 'X-Forwarded-Proto: https' http://localhost:8080/actuator/health)" = 200
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
