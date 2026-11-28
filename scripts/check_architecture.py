#!/usr/bin/env python3
"""Проверяет границы по свежему графу классов из Gradle codeMetrics."""
import json
import sys
from pathlib import Path


API = 'api:ru.smartcredit.api.'
CORE = API + 'application'
LAYERS = {CORE + suffix for suffix in ('.query', '.usecase', '.web')}
BANK = API + 'backoffice'
BANK_LAYERS = {BANK + suffix for suffix in ('.query', '.usecase', '.web')}
DOCUMENT = API + 'document'
DOCUMENT_LAYERS = {DOCUMENT + suffix for suffix in ('.query', '.usecase', '.web')}
CONTRACT = API + 'contract'
CHECKOUT = API + 'checkout'
CHECKOUT_INDEPENDENT = {CORE, CONTRACT, API + 'product', API + 'salesagent'}
BUSINESS = {API + name for name in ('assessment', 'contract', 'conveyor', 'document')}


def within(package, parent):
    return package == parent or package.startswith(parent + '.')


def violations(report):
    details = report['details']
    problems = ['Цикл пакетов: ' + ' -> '.join(cycle) for cycle in details['cycles']]
    for source, target in sorted({(edge['from'], edge['to']) for edge in details['edges']}):
        reason = None
        if source == CORE and target.startswith(API) and target not in {
            API + 'auth', API + 'common', API + 'observability', API + 'product', API + 'runtime',
        }:
            reason = 'ядро заявки зависит от сценариев или реализации другого модуля'
        elif within(target, CHECKOUT) and any(within(source, module) for module in CHECKOUT_INDEPENDENT):
            reason = 'обычный банковский или агентский сценарий зависит от модуля заказа'
        elif target.endswith('.web'):
            reason = 'прикладной код зависит от HTTP-слоя'
        elif target == CORE + '.usecase' and source != CORE + '.web':
            reason = 'другой модуль зависит от клиентских команд'
        elif target == BANK + '.usecase' and source != BANK + '.web':
            reason = 'другой модуль зависит от команд рабочего места банка'
        elif target == DOCUMENT + '.usecase' and source != DOCUMENT + '.web':
            reason = 'другой модуль зависит от команд загрузки и удаления документов'
        elif within(target, CONTRACT + '.signing') and not any(within(source, allowed) for allowed in (CORE + '.web', CONTRACT + '.signing')):
            reason = 'подписание договора доступно только клиентскому HTTP-сценарию'
        elif within(target, CONTRACT + '.disbursement') and not any(within(source, allowed) for allowed in (API + 'conveyor', CONTRACT + '.disbursement')):
            reason = 'выдача кредита доступна только конвейеру'
        elif source == BANK and target in BANK_LAYERS:
            reason = 'модели и правила рабочего места зависят от прикладных слоёв'
        elif source == DOCUMENT and target in DOCUMENT_LAYERS:
            reason = 'модели и правила документов зависят от прикладных слоёв'
        elif source == CORE + '.query' and (target in {CORE + '.usecase', API + 'conveyor', BANK} or target.startswith(BANK + '.')):
            reason = 'чтение заявки зависит от команд или конвейера'
        elif source == BANK + '.query' and target in {CORE + '.usecase', BANK + '.usecase', API + 'conveyor'}:
            reason = 'чтение рабочего места зависит от команд или конвейера'
        elif source == DOCUMENT + '.query' and target == API + 'conveyor':
            reason = 'чтение документов зависит от конвейера'
        elif any(source == module or source.startswith(module + '.') for module in BUSINESS) and target in (LAYERS | BANK_LAYERS):
            reason = 'бизнес-модуль зависит от прикладного слоя заявки или рабочего места банка'
        elif source.startswith(API + 'assessment') and target.startswith(API + 'document'):
            reason = 'скоринг зависит от реализации документов'
        elif source == API + 'company' and target == API + 'auth':
            reason = 'сервис компании зависит от авторизации HTTP-запроса'
        if reason:
            problems.append(f'{source} -> {target}: {reason}')
    problems += [f"{edge['from']} -> {edge['to']}: {edge['rule']}" for edge in details['violations']]
    return problems


def main():
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[1] / '.metrics/backend-code.json'
    problems = violations(json.loads(path.read_text()))
    if problems:
        print('\n'.join(problems), file=sys.stderr)
        return 1
    print('Архитектура: циклов пакетов и нарушений границ нет')
    return 0


if __name__ == '__main__':
    sys.exit(main())
