# syntax=docker/dockerfile:1.7
# Общий слой с Gradle и описаниями модулей; исходники компилируются только для выбранного образа.

FROM gradle:9.5.1-jdk21 AS build-base
WORKDIR /workspace
ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Dorg.gradle.vfs.watch=false"
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/libs.versions.toml gradle/libs.versions.toml

FROM build-base AS api-build
COPY fns-common/build.gradle.kts fns-common/gradle.lockfile fns-common/
COPY api/build.gradle.kts api/gradle.lockfile api/
COPY fns-common/src fns-common/src
COPY api/src api/src
RUN mkdir -p integration-mocks
# Тесты запускаются отдельным CI job; сборка образа не требует Docker Testcontainers.
RUN --mount=type=cache,id=sigmabank-gradle-api,target=/home/gradle/.gradle/caches,sharing=locked \
    gradle :api:bootJar -x test --console=plain

FROM build-base AS mocks-build
COPY fns-common/build.gradle.kts fns-common/gradle.lockfile fns-common/
COPY integration-mocks/build.gradle.kts integration-mocks/gradle.lockfile integration-mocks/
COPY fns-common/src fns-common/src
COPY integration-mocks/src integration-mocks/src
RUN mkdir -p api
RUN --mount=type=cache,id=sigmabank-gradle-mocks,target=/home/gradle/.gradle/caches,sharing=locked \
    gradle :integration-mocks:bootJar -x test --console=plain

FROM eclipse-temurin:21-jre-noble AS runtime-base
# Используем HTTPS и не продолжаем установку с незагруженными индексами пакетов.
RUN sed -i 's|http://|https://|g' /etc/apt/sources.list.d/ubuntu.sources \
 && apt-get -o Acquire::Retries=3 -o APT::Update::Error-Mode=any update \
 && apt-get -o Acquire::Retries=3 install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system app && useradd --system --gid app --home /app app
WORKDIR /app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8"

FROM runtime-base AS integration-mocks
USER root
RUN mkdir -p /data/operations && chown app:app /data/operations
ENV MOCKS_OPERATIONS_DIR=/data/operations
COPY --from=mocks-build /workspace/integration-mocks/build/libs/integration-mocks.jar /app/app.jar
USER app
EXPOSE 8090
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=10 \
  CMD curl -fsS http://localhost:8090/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM runtime-base AS api
# Tesseract (Apache-2.0) с русским языком — распознавание сканов документов
USER root
RUN apt-get -o Acquire::Retries=3 -o APT::Update::Error-Mode=any update \
 && apt-get -o Acquire::Retries=3 install -y --no-install-recommends tesseract-ocr tesseract-ocr-rus \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p /data/documents/.tmp /data/keys && chown -R app:app /data/documents /data/keys
COPY --from=api-build /workspace/api/build/libs/api.jar /app/app.jar
USER app
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=12 \
  CMD test "$(curl -sS -o /dev/null -w '%{http_code}' -H 'X-Forwarded-Proto: https' http://localhost:8080/actuator/health)" = 200
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
