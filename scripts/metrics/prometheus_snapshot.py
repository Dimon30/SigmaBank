"""Finite Prometheus samples and histogram deltas for a single controlled run."""
import math
import re
from collections import defaultdict


def parse(text):
    samples = {}
    for line in text.splitlines():
        if not line or line.startswith('#'):
            continue
        match = re.fullmatch(r'([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\{(.*)\})?\s+(\S+)(?:\s+.*)?', line)
        if not match:
            continue
        name, raw, value = match.groups()
        labels = tuple(sorted(re.findall(r'(\w+)="((?:[^"\\]|\\.)*)"', raw or '')))
        try:
            number = float(value)
            if math.isfinite(number):
                samples[(name, labels)] = number
        except ValueError:
            pass
    return samples


def quantile(buckets, q):
    if not buckets or buckets[-1][1] <= 0:
        return None
    rank = buckets[-1][1] * q
    previous_bound = previous_count = 0
    for bound, count in buckets:
        if count >= rank:
            if not math.isfinite(bound):
                return None  # Не выдаём переполнение последнего bucket за точную оценку.
            if count == previous_count:
                return bound
            return previous_bound + (bound - previous_bound) * (rank - previous_count) / (count - previous_count)
        previous_bound, previous_count = bound, count
    return None


def measurements(before_text, after_text, gauge_texts=()):
    before, after = parse(before_text), parse(after_text)
    result, histograms = [], defaultdict(list)
    def add(entity, metric, value, unit):
        result.append(dict(component='runtime', entity=entity, metric=metric, value=value, unit=unit))
    for (name, labels), value in after.items():
        if not name.startswith(('conveyor_', 'integration_', 'http_server_', 'http_client_', 'hikaricp_connections_acquire')):
            continue
        label_map = dict(labels)
        if label_map.get('uri', '').startswith(('/actuator/', '/api/v1/telemetry/', '/api/v1/events/')):
            continue
        stripped = tuple((k, v) for k, v in labels if k not in ('le', 'application', 'environment'))
        entity = name.removesuffix('_bucket').removesuffix('_count').removesuffix('_sum') + ' ' + ','.join(f'{k}={v}' for k, v in stripped)
        delta = value - before.get((name, labels), 0)
        if delta < 0:
            continue  # Сброс процесса делает эту серию непригодной для сравнения.
        if name.endswith('_bucket'):
            histograms[entity].append((float(label_map['le']), delta))
        elif name.endswith('_count'):
            add(entity, 'count', delta, 'samples')
        elif name.endswith('_sum'):
            add(entity, 'total', delta, 'seconds' if '_seconds_' in name else 'number')
    for entity, buckets in histograms.items():
        buckets.sort()
        for q in (0.5, 0.95, 0.99):
            value = quantile(buckets, q)
            if value is not None:
                add(entity, f'p{q*100:g}', value, 'seconds')
    peaks = defaultdict(list)
    for text in [*gauge_texts, after_text]:
        for (name, labels), value in parse(text).items():
            if name in ('process_cpu_usage', 'jvm_memory_used_bytes', 'hikaricp_connections_active',
                        'hikaricp_connections_pending', 'conveyor_queue_ready', 'conveyor_queue_running'):
                key = name + ' ' + ','.join(f'{k}={v}' for k, v in labels if k not in ('application','environment'))
                peaks[key].append(value)
    for key, values in peaks.items():
        add(key, 'sampled_max', max(values), 'bytes' if key.startswith('jvm_memory') else 'number')
    return result
