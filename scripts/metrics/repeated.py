"""Summarise independent benchmark repetitions without losing failures or missing data."""
from collections import defaultdict
from statistics import median

REQUIRED = {('load', 'http_req_duration', 'p(95)'), ('load', 'application_total_ms', 'p(95)'),
            ('load', 'application_completed', 'rate'), ('load', 'checks', 'rate'),
            ('load', 'api_4xx', 'rate'), ('load', 'api_5xx', 'rate')}


def aggregate(repetitions, expected):
    if not 3 <= expected <= 10:
        raise ValueError('Use 3 to 10 independent repetitions')
    groups = defaultdict(list)
    for repetition in repetitions:
        for row in repetition['measurements']:
            groups[(row['component'], row['entity'], row['metric'], row['unit'])].append(row['value'])
    measurements, statistics, missing = [], [], []
    for (component, entity, metric, unit), values in sorted(groups.items()):
        key = dict(component=component, entity=entity, metric=metric, unit=unit)
        # A missing observation must never become zero or a complete-looking median.
        if len(values) != expected:
            missing.append({**key, 'samples': len(values)})
            continue
        method = 'median'
        if component == 'load' and metric == 'rate':
            if entity in ('application_completed', 'checks'):
                method = 'minimum'
            elif entity in ('api_4xx', 'api_5xx', 'http_req_failed'):
                method = 'maximum'
        result = min(values) if method == 'minimum' else max(values) if method == 'maximum' else median(values)
        measurements.append({**key, 'value': result})
        statistics.append({**key, 'median': median(values), 'min': min(values), 'max': max(values),
                           'samples': len(values), 'aggregation': method})
    complete = {(m['component'], m['entity'], m['metric']) for m in measurements}
    status = ('failed' if len(repetitions) != expected or any(r['status'] != 'ok' for r in repetitions)
              else 'partial' if not REQUIRED <= complete else 'ok')
    return measurements, dict(repetitions=repetitions, statistics=statistics, missing=missing,
                              expected_repetitions=expected, completed_repetitions=len(repetitions)), status
