from support import ROOT
import unittest
from repeated import aggregate, REQUIRED


def sample(value, status='ok', **overrides):
    rows=[dict(component=c,entity=e,metric=m,unit='ms' if m=='p(95)' else 'ratio',
               value=overrides.get(e,1 if m=='rate' and e in ('checks','application_completed') else 0 if m=='rate' else value))
          for c,e,m in sorted(REQUIRED)]
    return dict(status=status, measurements=rows)


class RepeatedBenchmarkTests(unittest.TestCase):
    def test_timings_use_median_and_keep_observed_range_and_originals(self):
        runs=[sample(x) for x in (10,12,100)]
        rows,details,status=aggregate(runs,3)
        row=next(m for m in rows if m['entity']=='http_req_duration')
        spread=next(m for m in details['statistics'] if m['entity']=='http_req_duration')
        self.assertEqual(row['value'],12)
        self.assertEqual((spread['min'],spread['max'],spread['samples']),(10,100,3))
        self.assertEqual(details['repetitions'],runs)
        self.assertEqual(status,'ok')

    def test_bad_repetition_is_never_hidden_by_successful_majority(self):
        rows,_,status=aggregate([sample(10),sample(11),sample(12,'failed',api_5xx=.2,application_completed=.8)],3)
        values={r['entity']:r['value'] for r in rows}
        self.assertEqual(values['api_5xx'],.2)
        self.assertEqual(values['application_completed'],.8)
        self.assertEqual(status,'failed')

    def test_missing_required_measurement_is_not_zero_or_shortened_median(self):
        runs=[sample(x) for x in (10,12,14)]
        runs[1]['measurements']=[r for r in runs[1]['measurements'] if r['entity']!='http_req_duration']
        rows,details,status=aggregate(runs,3)
        self.assertFalse(any(r['entity']=='http_req_duration' for r in rows))
        self.assertEqual(next(r['samples'] for r in details['missing'] if r['entity']=='http_req_duration'),2)
        self.assertEqual(status,'partial')

    def test_interrupted_suite_retains_partial_results_with_failed_status(self):
        rows,details,status=aggregate([sample(10)],3)
        self.assertEqual(rows,[])
        self.assertEqual(details['completed_repetitions'],1)
        self.assertEqual(status,'failed')

    def test_optional_resource_series_does_not_invalidate_complete_load_series(self):
        runs=[sample(x) for x in (10,12,14)]
        runs[0]['measurements'].append(dict(component='runtime',entity='optional',metric='count',unit='number',value=1))
        rows,details,status=aggregate(runs,3)
        self.assertFalse(any(r['entity']=='optional' for r in rows))
        self.assertTrue(details['missing'])
        self.assertEqual(status,'ok')

    def test_single_run_cannot_be_presented_as_repeated_benchmark(self):
        with self.assertRaises(ValueError):
            aggregate([sample(10)],1)
