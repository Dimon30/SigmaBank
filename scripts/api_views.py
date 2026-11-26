"""Модели сценариев поверх сгруппированного сетевого контракта."""


def response_view(value):
    if not isinstance(value, dict):
        return value
    if 'details' in value and 'terms' in value and 'credit' in value:
        details, credit = value['details'], value['credit']
        return {**details['identity'], **details['form'], **details['lifecycle'], **value['terms'],
                **credit['review'], 'offer': credit['offer'], 'contract': credit['contract'],
                'documents': value['documents'], 'timeline': value['timeline']}
    if 'context' in value and 'sourcesSection' in value and 'credit' in value:
        context, sources, credit = value['context'], value['sourcesSection'], value['credit']
        return {'application': context['application']['details'], 'actions': context['application']['actions'],
                'company': context['company'], 'documents': context['documents'],
                **{key: sources[key] for key in ['taxpayer', 'statements', 'creditReport', 'turnover']},
                'sources': sources['states'], **credit['assessment'], 'scoring': credit['scoring'],
                'contract': credit['contract'], 'timeline': value['timeline']}
    return value
