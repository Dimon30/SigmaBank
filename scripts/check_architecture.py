#!/usr/bin/env python3
"""Проверяет границы по свежему графу классов из Gradle codeMetrics."""
import json
import sys
from pathlib import Path


API = 'api:ru.smartcredit.api.'
CORE = API + 'application'
LAYERS = {CORE + suffix for suffix in ('.query', '.usecase', '.web')}


def violations(report):
    details = report['details']
    problems = ['Цикл пакетов: ' + ' -> '.join(cycle) for cycle in details['cycles']]
    for source, target in sorted({(edge['from'], edge['to']) for edge in details['edges']}):
        reason = None
        if source == CORE and target.startswith(API) and target not in {
            API + 'auth', API + 'common', API + 'observability', API + 'product',
        }:
            reason = 'ядро заявки зависит от сценариев или реализации другого модуля'
        elif target.endswith('.web'):
            reason = 'прикладной код зависит от HTTP-слоя'
        elif target == CORE + '.usecase' and source != CORE + '.web':
            reason = 'другой модуль зависит от клиентских команд'
        elif source == CORE + '.query' and target in {CORE + '.usecase', API + 'conveyor', API + 'backoffice'}:
            reason = 'чтение заявки зависит от команд или конвейера'
        elif source in {API + name for name in ('assessment', 'contract', 'conveyor', 'document')} and target in LAYERS:
            reason = 'бизнес-модуль зависит от клиентского слоя заявки'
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
