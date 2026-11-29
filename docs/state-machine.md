# Диаграмма состояний заявки

Кредитная заявка начинается с `DRAFT`. При очной продаже этот статус появляется, когда представитель компании принимает заказ агента. Сам заказ и проверка полномочий имеют свои статусы. [Порядок очной продажи](sales-referrals.md)

```mermaid
stateDiagram-v2
    [*] --> DRAFT: клиент создал черновик
    DRAFT --> SUBMITTED: клиент отправил
    DRAFT --> CANCELLED: клиент отозвал черновик

    SUBMITTED --> CHECKING: конвейер
    CHECKING --> ENRICHMENT: данные полные и корректные
    CHECKING --> INFO_REQUESTED: не хватает данных
    ENRICHMENT --> SCORING: источники ответили
    ENRICHMENT --> MANUAL_REVIEW: источник недоступен после ретраев
    SCORING --> APPROVED: политика — одобрить
    SCORING --> COUNTER_OFFER: политика — иные условия
    SCORING --> REJECTED: стоп-фактор
    SCORING --> INFO_REQUESTED: нужны документы
    SCORING --> MANUAL_REVIEW: серая зона / сумма выше авто-лимита / расхождения

    MANUAL_REVIEW --> APPROVED: аналитик
    MANUAL_REVIEW --> COUNTER_OFFER: аналитик
    MANUAL_REVIEW --> REJECTED: аналитик
    MANUAL_REVIEW --> INFO_REQUESTED: аналитик

    INFO_REQUESTED --> CHECKING: клиент отправил ответ банку
    INFO_REQUESTED --> CANCELLED: клиент отозвал

    APPROVED --> OFFER_ACCEPTED: клиент принял
    COUNTER_OFFER --> OFFER_ACCEPTED: клиент принял
    APPROVED --> DECLINED: клиент отказался
    COUNTER_OFFER --> DECLINED: клиент отказался

    OFFER_ACCEPTED --> SIGNED: клиент подписал (ПЭП)
    SIGNED --> ISSUED: выдача в АБС

    SUBMITTED --> CANCELLED: клиент отозвал
    CHECKING --> CANCELLED: клиент отозвал

    ISSUED --> [*]
    REJECTED --> [*]
    DECLINED --> [*]
    CANCELLED --> [*]
```

## Правила

- Переходы разрешены **только** по таблице ниже; любой другой переход отклоняется с ошибкой `409 INVALID_TRANSITION`.
- Каждый переход в той же транзакции пишет событие в `application_events`: кто (клиент, сотрудник, система), когда, из какого статуса в какой, что изменилось.
- После фиксации перехода сервер передаёт событие через SSE пользователям с доступом к заявке. При восстановлении соединения клиент использует `Last-Event-ID` для получения пропущенных событий.

## Таблица переходов

| Из | В | Кто инициирует |
|---|---|---|
| — | `DRAFT` | клиент |
| `DRAFT` | `SUBMITTED`, `CANCELLED` | клиент |
| `SUBMITTED` | `CHECKING` | система |
| `CHECKING` | `ENRICHMENT`, `INFO_REQUESTED` | система |
| `ENRICHMENT` | `SCORING`, `MANUAL_REVIEW` | система |
| `SCORING` | `APPROVED`, `COUNTER_OFFER`, `REJECTED`, `INFO_REQUESTED`, `MANUAL_REVIEW` | система (кредитная политика) |
| `MANUAL_REVIEW` | `APPROVED`, `COUNTER_OFFER`, `REJECTED`, `INFO_REQUESTED` | аналитик / руководитель |
| `INFO_REQUESTED` | `CHECKING` | клиент отправил ответ с текстом, новыми документами или обоими |
| `SUBMITTED`, `CHECKING`, `INFO_REQUESTED` | `CANCELLED` | клиент (отзыв до решения) |
| `APPROVED`, `COUNTER_OFFER` | `OFFER_ACCEPTED`, `DECLINED` | клиент |
| `OFFER_ACCEPTED` | `SIGNED` | клиент (подписание ПЭП) |
| `SIGNED` | `ISSUED` | система (выдача в АБС) |

Терминальные статусы: `ISSUED`, `REJECTED`, `DECLINED`, `CANCELLED`.

## Что видит клиент

| Внутренние статусы | Шаг в кабинете | Что дальше |
|---|---|---|
| `DRAFT` | Черновик | Заполните и отправьте заявку |
| `SUBMITTED`, `CHECKING` | Проверяем данные | Ничего делать не нужно |
| `ENRICHMENT`, `SCORING` | Оцениваем заявку | Ничего делать не нужно |
| `MANUAL_REVIEW` | Заявку рассматривает специалист | Ничего делать не нужно |
| `INFO_REQUESTED` | **Нужны данные** | Ответьте на вопрос банка или загрузите документы |
| `APPROVED`, `COUNTER_OFFER` | **Решение готово** | Примите или отклоните предложение |
| `OFFER_ACCEPTED` | **Подпишите договор** | Подтвердите подписание паролем |
| `SIGNED` | Выдаём кредит | Ничего делать не нужно |
| `ISSUED` | Кредит выдан | График платежей в кабинете |
| `REJECTED` | Отказ | Причины в заявке, переход к подбору другого продукта |
| `DECLINED`, `CANCELLED` | Закрыта | Можно подать новую заявку |
