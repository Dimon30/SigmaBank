import unittest
import subprocess
import sys
import uuid
import json
from pathlib import Path
from prometheus_snapshot import parse, measurements, quantile


class HistogramTests(unittest.TestCase):
    def test_histogram_is_difference_between_start_and_finish(self):
        before = 'conveyor_stage_seconds_bucket{component="CHECK",le="1.0"} 10\nconveyor_stage_seconds_bucket{component="CHECK",le="+Inf"} 10'
        after = 'conveyor_stage_seconds_bucket{component="CHECK",le="1.0"} 12\nconveyor_stage_seconds_bucket{component="CHECK",le="+Inf"} 12'
        rows = measurements(before, after)
        self.assertAlmostEqual(next(m['value'] for m in rows if m['metric'] == 'p95'), .95)

    def test_overflow_does_not_invent_a_percentile(self):
        self.assertIsNone(quantile([(1, 1), (float('inf'), 10)], .95))

    def test_missing_and_nan_are_not_zero(self):
        self.assertEqual(parse('x NaN\ny +Inf'), {})
        self.assertEqual(measurements('', ''), [])

    def test_histograms_keep_stages_separate(self):
        data = '\n'.join(f'conveyor_stage_seconds_bucket{{component="{stage}",le="{le}"}} {count}'
                         for stage, count in [('CHECK', 2), ('ENRICH', 7)] for le in ['1', '+Inf'])
        rows = measurements('', data)
        self.assertEqual(len([r for r in rows if r['metric']=='p95']), 2)


class TimingTests(unittest.TestCase):
    def test_wrapper_preserves_existing_check_exit_status(self):
        root=Path(__file__).resolve().parents[2]
        label='selftest-'+uuid.uuid4().hex
        file=root/'.metrics/timings'/f'{label}.json'
        try:
            result=subprocess.run([sys.executable,str(root/'scripts/metrics/timed.py'),label,'--',sys.executable,'-c','raise SystemExit(7)'])
            self.assertEqual(result.returncode,7)
            data=json.loads(file.read_text())
            self.assertEqual(data['exit_code'],7)
            self.assertGreaterEqual(data['duration_seconds'],0)
        finally:
            file.unlink(missing_ok=True)


if __name__ == '__main__':
    unittest.main()
