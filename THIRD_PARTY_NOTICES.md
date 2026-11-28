# THIRD_PARTY_NOTICES

Перечень сторонних компонентов, моделей, наборов данных и сервисов, используемых в решении, а также смоделированных интеграций. Платные компоненты, подписки, API, шрифты и контент не используются ([ADR-0008](docs/adr/0008-only-free-resources.md)).

> Ключевые компоненты перечислены ниже вручную. Полный перечень зависимостей сервера с лицензиями — в конце файла: его формирует скрипт `scripts/backend_licenses.py` из lock-файлов Gradle и POM-файлов. Лицензии зависимостей и сервера, и фронтенда проверяются в CI по списку разрешённых: `scripts/backend_licenses.py --check` и `frontend/scripts/check-licenses.mjs`.

## Смоделированные интеграции

Ни одна внешняя система не вызывается вживую — все воспроизводятся контейнером `integration-mocks` на синтетических данных. Форматы взяты из официальных источников ([docs/sources.md](docs/sources.md)).

| Внешняя система | Как смоделирована | Официальный формат, по которому смоделирована |
|---|---|---|
| ЕГРЮЛ / ЕГРИП (ФНС России) | Выписка о компании или ИП по ИНН | Форматы сведений ЕГРЮЛ версии 4.07 и ЕГРИП версии 4.06 (XSD к приказу ФНС России от 06.06.2023 № ЕД-7-14/382@; схемы лежат в `backend/fns-common/src/main/resources/fns/xsd`) |
| ФНС «Прозрачный бизнес» | Сведения о налогоплательщике по ИНН | Состав открытых сведений, п. 1.1 ст. 102 НК РФ |
| ГИР БО (ФНС России) | Бухгалтерская отчётность по ИНН | Формы 0710001/0710002 по ФСБУ 4/2023 |
| Бюро кредитных историй | Кредитный отчёт по ИНН с согласия клиента | Состав кредитной истории по 218-ФЗ |
| АБС банка | Обороты по счёту, выдача кредита | Упрощённый контракт (открытого стандарта нет) |
| Подписание документов | Простая электронная подпись паролем от кабинета | 63-ФЗ, ст. 9 |

## Модели

| Модель | Лицензия | Как используется |
|---|---|---|
| Qwen3-4B-Instruct-2507 (Alibaba Cloud, Qwen Team), квантизация Q4_K_M, тег Ollama `qwen3:4b-instruct-2507-q4_K_M` | Apache-2.0 | Опционально (профиль `ai`): помощник клиента и саммари досье. Скачивается из реестра Ollama при первом запуске профиля, в репозиторий не входит |
| Любая модель из уже установленного Ollama (`LLM_BASE_URL`, `LLM_MODEL`); проверено с `qwen3.5:9b-mlx` | Apache-2.0 (проверено командой `ollama show --license`) | Альтернатива профилю `ai`: модель не скачивается и в решение не входит. Модели с некоммерческими лицензиями (например, Qwen Research License) не используем |

## Мониторинг и измерения

| Компонент | Версия | Лицензия | Назначение |
|---|---|---|---|
| Prometheus | 3.5.0 | Apache-2.0 | Отдельный сервис временных рядов |
| Grafana OSS | 12.2.0 | AGPL-3.0-only | Отдельный неизменённый сервис панели разработчиков |
| k6 | 1.3.0 | AGPL-3.0-only | Отдельный инструмент нагрузочных прогонов |
| psycopg / psycopg-binary | 3.2.6 | LGPL-3.0-or-later | Драйвер отдельного приёмника истории; binary включает libpq и зависимости по их лицензиям |
| ASM | 9.8 | BSD-3-Clause | Анализ JVM-классов при сборке |
| Kotlin compiler embeddable | 2.3.21 | Apache-2.0 | PSI-анализ исходного Kotlin при сборке |
| JaCoCo | 0.8.14 | EPL-2.0 | Покрытие backend-тестов |
| web-vitals | 5.1.0 | Apache-2.0 | LCP, INP и CLS обоих фронтендов |
| v8-to-istanbul | 9.3.0 | ISC | Покрытие исходного TypeScript по браузерным сценариям |

Сервисы запускаются локально из открытых образов, без регистрации и платных API. Grafana/k6 не встраиваются в приложение и не модифицируются. Конфигурация панели хранится в `monitoring/`.

## Наборы данных

Сторонние наборы данных не используются. Все демо-данные (компании, сотрудники, заявки, документы, финансовые показатели, тексты ленты) синтетические и созданы командой.

## Сервер (backend)

| Компонент | Версия | Лицензия |
|---|---|---|
| Kotlin (стандартная библиотека, рефлексия) | 2.3.21 | Apache-2.0 |
| Spring Boot, Spring Framework (в т. ч. Spring JDBC), Spring Security | 4.1.1 / 7.0.9 / 7.1.1 | Apache-2.0 |
| Hibernate Validator (Bean Validation) | 9.1.3 | Apache-2.0 |
| Jackson (databind, Kotlin) | 3.1.5 | Apache-2.0 |
| Nimbus JOSE + JWT (через Spring Security) | — | Apache-2.0 |
| Flyway | 12.4.0 | Apache-2.0 |
| PostgreSQL JDBC Driver | 42.7.13 | BSD-2-Clause |
| springdoc-openapi, Swagger UI | 3.1.1 | Apache-2.0 |
| Resilience4j | 2.4.0 | Apache-2.0 |
| Apache PDFBox | 3.0.8 | Apache-2.0 |
| Apache Tomcat (встроенный) | 11.0.24 | Apache-2.0 |
| Logback | 1.5.38 | EPL-1.0 / LGPL-2.1 (двойная) |
| JUnit (тесты) | 6.0.3 | EPL-2.0 |
| Testcontainers (тесты) | 2.0.5 | MIT |
| MockK (тесты) | 1.14.11 | Apache-2.0 |
| Gradle (сборка) | 9.5.1 | Apache-2.0 |

## Клиентские приложения (frontend)

| Компонент | Версия | Лицензия |
|---|---|---|
| Дизайн-система Альфа-Банка `@alfalab/core-components-*` | набор 50.37.0 | MIT |
| React, React DOM | 19.3.1 | MIT |
| React Router | 7.18.4 | MIT |
| TanStack Query | 5.104.5 | MIT |
| React Hook Form, @hookform/resolvers | 7.90.0 / 5.9.2 | MIT |
| Zod | 4.6.7 | MIT |
| @microsoft/fetch-event-source | 2.0.1 | MIT |
| Vite, @vitejs/plugin-react (сборка) | 7.3.7 / 5.2.0 | MIT |
| TypeScript (сборка) | 5.9.3 | Apache-2.0 |
| openapi-typescript (генерация типов) | 7.13.0 | MIT |

Полный актуальный список production-зависимостей фронтенда и их лицензий: `cd frontend && pnpm licenses list --prod --json`. CI проверяет этот список скриптом `frontend/scripts/check-licenses.mjs`.

## Инфраструктура и образы

| Компонент | Образ / версия | Лицензия |
|---|---|---|
| PostgreSQL | `postgres:17-alpine` | PostgreSQL License |
| nginx (unprivileged) | `nginxinc/nginx-unprivileged:1.30-alpine` | BSD-2-Clause |
| Eclipse Temurin JRE | `eclipse-temurin:21-jre-noble` | GPL-2.0 with Classpath Exception |
| Gradle (образ сборки) | `gradle:9.5.1-jdk21` | Apache-2.0 |
| Node.js (образ сборки) | `node:24-bookworm-slim` | MIT |
| Tesseract OCR и языковые модели `rus`, `eng` (tessdata) | пакеты Ubuntu `tesseract-ocr`, `tesseract-ocr-rus`, `tesseract-ocr-eng` | Apache-2.0 |
| Ollama (профиль `ai`) | `ollama/ollama:0.40.6` | MIT |

## Инструменты тестирования

| Компонент | Версия | Лицензия | Как используется |
|---|---|---|---|
| Playwright (`@playwright/test`) | 1.63.0 | Apache-2.0 | Сквозной тест в браузере (`tests/e2e/`). Браузеры Playwright не скачиваются: тест управляет уже установленным Google Chrome (`channel: 'chrome'`), сам Chrome в решение не входит |

## Сайт документации

| Компонент | Версия | Лицензия | Как используется |
|---|---|---|---|
| Docusaurus (`@docusaurus/core`, `preset-classic`, `theme-mermaid`) | 3.10.2 | MIT | Сайт документации (`docs-site/`) из README и `docs/`. Поиск Algolia не подключён: он требует регистрации |
| Mermaid | 12.2.0 | MIT | Схемы в документах (подключается через `@docusaurus/theme-mermaid`) |

Сайт — инструмент для чтения документации, в стенд и образы он не входит. Полный список зависимостей и их лицензий: `cd docs-site && pnpm licenses list --prod --json`. CI проверяет его тем же скриптом `frontend/scripts/check-licenses.mjs` с дополнением `docs-site/license-policy.json`: в зависимостях Docusaurus и Mermaid встречаются и другие свободные лицензии — MIT-0, Python-2.0 (`argparse`), CC-BY-4.0 (данные `caniuse-lite`), EPL-2.0 (`elkjs`), BlueOak-1.0.0 (`sax`).

## Шрифты и изображения

В интерфейсе сторонние шрифты и изображения не встраиваются: используется системный шрифтовой стек; фирменный шрифт Альфа-Банка не используется.

Демо-документы (PDF декларации и отчётности, которые формирует симулятор) набраны шрифтом **DejaVu Sans 2.37** (взят из пакета Ubuntu `fonts-dejavu-core`). Лицензия — Bitstream Vera Fonts License (изменения DejaVu — общественное достояние): свободное использование и распространение при сохранении уведомления. Текст лицензии: `backend/fns-common/src/main/resources/fns/fonts/DejaVu-LICENSE.txt`.

## Сервер — полный перечень зависимостей

<!-- backend-licenses:start -->

Сформировано скриптом `scripts/backend_licenses.py` из lock-файлов Gradle (runtimeClasspath модулей api, integration-mocks, fns-common) и POM-файлов: 168 библиотек. Сводка: Apache-2.0 — 156, MIT — 5, EPL-2.0 / LGPL-2.1 — 2, BSD-3-Clause — 2, EPL-2.0 / GPL-2.0-with-classpath-exception — 1, BSD-2-Clause / CC0-1.0 — 1, BSD-2-Clause — 1.

| Группа | Артефакт | Версия | Лицензия |
|---|---|---|---|
| ch.qos.logback | logback-classic | 1.5.38 | EPL-2.0 / LGPL-2.1 |
| ch.qos.logback | logback-core | 1.5.38 | EPL-2.0 / LGPL-2.1 |
| com.fasterxml | classmate | 1.7.3 | Apache-2.0 |
| com.fasterxml.jackson | jackson-bom | 2.22.1 | Apache-2.0 |
| com.fasterxml.jackson.core | jackson-annotations | 2.22 | Apache-2.0 |
| com.fasterxml.jackson.core | jackson-core | 2.22.1 | Apache-2.0 |
| com.fasterxml.jackson.core | jackson-databind | 2.22.1 | Apache-2.0 |
| com.fasterxml.jackson.dataformat | jackson-dataformat-yaml | 2.22.1 | Apache-2.0 |
| com.fasterxml.jackson.datatype | jackson-datatype-jsr310 | 2.22.1 | Apache-2.0 |
| com.nimbusds | nimbus-jose-jwt | 10.9.1 | Apache-2.0 |
| com.zaxxer | HikariCP | 7.0.2 | Apache-2.0 |
| commons-logging | commons-logging | 1.4.0 | Apache-2.0 |
| io.github.resilience4j | resilience4j-circuitbreaker | 2.4.0 | Apache-2.0 |
| io.github.resilience4j | resilience4j-core | 2.4.0 | Apache-2.0 |
| io.micrometer | micrometer-commons | 1.17.1 | Apache-2.0 |
| io.micrometer | micrometer-core | 1.17.1 | Apache-2.0 |
| io.micrometer | micrometer-jakarta9 | 1.17.1 | Apache-2.0 |
| io.micrometer | micrometer-observation | 1.17.1 | Apache-2.0 |
| io.micrometer | micrometer-registry-prometheus | 1.17.1 | Apache-2.0 |
| io.netty | netty-buffer | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-codec | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-codec-base | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-codec-compression | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-codec-http | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-codec-http2 | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-codec-marshalling | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-codec-protobuf | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-common | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-handler | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-resolver | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-transport | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-transport-classes-epoll | 4.2.17.Final | Apache-2.0 |
| io.netty | netty-transport-native-unix-common | 4.2.17.Final | Apache-2.0 |
| io.prometheus | prometheus-metrics-config | 1.7.0 | Apache-2.0 |
| io.prometheus | prometheus-metrics-core | 1.7.0 | Apache-2.0 |
| io.prometheus | prometheus-metrics-exposition-formats | 1.7.0 | Apache-2.0 |
| io.prometheus | prometheus-metrics-exposition-textformats | 1.7.0 | Apache-2.0 |
| io.prometheus | prometheus-metrics-model | 1.7.0 | Apache-2.0 |
| io.prometheus | prometheus-metrics-tracer-common | 1.7.0 | Apache-2.0 |
| io.swagger.core.v3 | swagger-annotations-jakarta | 2.2.55 | Apache-2.0 |
| io.swagger.core.v3 | swagger-core-jakarta | 2.2.55 | Apache-2.0 |
| io.swagger.core.v3 | swagger-models-jakarta | 2.2.55 | Apache-2.0 |
| jakarta.activation | jakarta.activation-api | 2.1.4 | BSD-3-Clause |
| jakarta.annotation | jakarta.annotation-api | 3.0.0 | EPL-2.0 / GPL-2.0-with-classpath-exception |
| jakarta.validation | jakarta.validation-api | 3.1.1 | Apache-2.0 |
| jakarta.xml.bind | jakarta.xml.bind-api | 4.0.5 | BSD-3-Clause |
| org.apache.commons | commons-lang3 | 3.20.0 | Apache-2.0 |
| org.apache.httpcomponents.client5 | httpclient5 | 5.6.4 | Apache-2.0 |
| org.apache.httpcomponents.core5 | httpcore5 | 5.4.3 | Apache-2.0 |
| org.apache.httpcomponents.core5 | httpcore5-h2 | 5.4.3 | Apache-2.0 |
| org.apache.logging.log4j | log4j-api | 2.25.5 | Apache-2.0 |
| org.apache.logging.log4j | log4j-to-slf4j | 2.25.5 | Apache-2.0 |
| org.apache.pdfbox | fontbox | 3.0.8 | Apache-2.0 |
| org.apache.pdfbox | pdfbox | 3.0.8 | Apache-2.0 |
| org.apache.pdfbox | pdfbox-io | 3.0.8 | Apache-2.0 |
| org.apache.tomcat.embed | tomcat-embed-core | 11.0.24 | Apache-2.0 |
| org.apache.tomcat.embed | tomcat-embed-el | 11.0.24 | Apache-2.0 |
| org.apache.tomcat.embed | tomcat-embed-websocket | 11.0.24 | Apache-2.0 |
| org.checkerframework | checker-qual | 3.55.1 | MIT |
| org.flywaydb | flyway-core | 12.4.0 | Apache-2.0 |
| org.flywaydb | flyway-database-postgresql | 12.4.0 | Apache-2.0 |
| org.hdrhistogram | HdrHistogram | 2.2.2 | BSD-2-Clause / CC0-1.0 |
| org.hibernate.validator | hibernate-validator | 9.1.3.Final | Apache-2.0 |
| org.jboss.logging | jboss-logging | 3.6.3.Final | Apache-2.0 |
| org.jetbrains | annotations | 13.0 | Apache-2.0 |
| org.jetbrains.kotlin | kotlin-reflect | 2.3.21 | Apache-2.0 |
| org.jetbrains.kotlin | kotlin-stdlib | 2.3.21 | Apache-2.0 |
| org.jspecify | jspecify | 1.0.1 | Apache-2.0 |
| org.postgresql | postgresql | 42.7.13 | BSD-2-Clause |
| org.reactivestreams | reactive-streams | 1.0.4 | MIT |
| org.slf4j | jul-to-slf4j | 2.0.18 | MIT |
| org.slf4j | slf4j-api | 2.0.18 | MIT |
| org.springdoc | springdoc-openapi-starter-common | 3.1.1 | Apache-2.0 |
| org.springdoc | springdoc-openapi-starter-webmvc-api | 3.1.1 | Apache-2.0 |
| org.springdoc | springdoc-openapi-starter-webmvc-ui | 3.1.1 | Apache-2.0 |
| org.springframework | spring-aop | 7.0.9 | Apache-2.0 |
| org.springframework | spring-beans | 7.0.9 | Apache-2.0 |
| org.springframework | spring-context | 7.0.9 | Apache-2.0 |
| org.springframework | spring-core | 7.0.9 | Apache-2.0 |
| org.springframework | spring-expression | 7.0.9 | Apache-2.0 |
| org.springframework | spring-jdbc | 7.0.9 | Apache-2.0 |
| org.springframework | spring-tx | 7.0.9 | Apache-2.0 |
| org.springframework | spring-web | 7.0.9 | Apache-2.0 |
| org.springframework | spring-webmvc | 7.0.9 | Apache-2.0 |
| org.springframework.boot | spring-boot | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-actuator | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-actuator-autoconfigure | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-autoconfigure | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-dependencies | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-flyway | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-health | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-http-client | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-http-converter | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-jackson | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-jdbc | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-micrometer-metrics | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-micrometer-observation | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-persistence | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-restclient | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-security | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-security-oauth2-resource-server | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-servlet | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-sql | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-actuator | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-flyway | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-jackson | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-jdbc | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-logging | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-micrometer-metrics | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-oauth2-resource-server | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-restclient | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-security | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-tomcat | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-tomcat-runtime | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-validation | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-starter-webmvc | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-tomcat | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-transaction | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-validation | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-web-server | 4.1.1 | Apache-2.0 |
| org.springframework.boot | spring-boot-webmvc | 4.1.1 | Apache-2.0 |
| org.springframework.security | spring-security-config | 7.1.1 | Apache-2.0 |
| org.springframework.security | spring-security-core | 7.1.1 | Apache-2.0 |
| org.springframework.security | spring-security-crypto | 7.1.1 | Apache-2.0 |
| org.springframework.security | spring-security-oauth2-core | 7.1.1 | Apache-2.0 |
| org.springframework.security | spring-security-oauth2-jose | 7.1.1 | Apache-2.0 |
| org.springframework.security | spring-security-oauth2-resource-server | 7.1.1 | Apache-2.0 |
| org.springframework.security | spring-security-web | 7.1.1 | Apache-2.0 |
| org.webjars | swagger-ui | 5.32.14 | Apache-2.0 |
| org.webjars | webjars-locator-lite | 1.1.4 | MIT |
| org.yaml | snakeyaml | 2.6 | Apache-2.0 |
| software.amazon.awssdk | annotations | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | apache5-client | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | arns | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | auth | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | aws-core | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | aws-query-protocol | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | aws-xml-protocol | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | checksums | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | checksums-spi | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | crt-core | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | endpoints-spi | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | eventstream | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | http-auth | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | http-auth-aws | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | http-auth-aws-eventstream | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | http-auth-spi | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | http-client-spi | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | identity-spi | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | json-utils | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | metrics-spi | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | netty-nio-client | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | profiles | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | protocol-core | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | regions | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | retries | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | retries-spi | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | s3 | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | sdk-core | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | third-party-jackson-core | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | url-connection-client | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | utils | 2.57.5 | Apache-2.0 |
| software.amazon.awssdk | utils-lite | 2.57.5 | Apache-2.0 |
| tools.jackson | jackson-bom | 3.1.5 | Apache-2.0 |
| tools.jackson.core | jackson-core | 3.1.5 | Apache-2.0 |
| tools.jackson.core | jackson-databind | 3.1.5 | Apache-2.0 |
| tools.jackson.module | jackson-module-kotlin | 3.1.5 | Apache-2.0 |

<!-- backend-licenses:end -->

Локальное S3-хранилище: SeaweedFS 4.55, Apache-2.0 ([исходники и лицензия](https://github.com/seaweedfs/seaweedfs/tree/4.55)). Сборка из официального бинарного релиза и контрольные суммы: `deploy/object-store/Dockerfile`.
