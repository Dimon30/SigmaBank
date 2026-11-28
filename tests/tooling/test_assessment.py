from support import ROOT
import unittest
from assessment import classify, match, assessment_cte


class AssessmentTests(unittest.TestCase):
    def assess(self, metric, entity, value):
        r=match(metric,entity)
        return classify(value,r.mode,r.good,r.warning)

    def test_web_vitals_inclusive_official_boundaries(self):
        for vital,good,bad in [('LCP',2500,4000),('INP',200,500),('CLS',.1,.25)]:
            self.assertEqual(self.assess('p75',vital,good),'Норма')
            self.assertEqual(self.assess('p75',vital,bad),'Внимание')
            self.assertEqual(self.assess('p75',vital,bad+1),'Критично')

    def test_higher_coverage_and_lower_complexity_have_opposite_directions(self):
        self.assertEqual(self.assess('coverage.branch','api',49),'Критично')
        self.assertEqual(self.assess('coverage.branch','api',70),'Норма')
        self.assertEqual(self.assess('complexity','method',10),'Норма')
        self.assertEqual(self.assess('complexity','method',21),'Критично')

    def test_coupling_characteristics_are_not_arbitrarily_red(self):
        for metric in ['ca','ce','instability']:
            self.assertEqual(self.assess(metric,'component',100),'Нужен контекст')
        self.assertEqual(self.assess('lcom4','class',20),'Внимание')
        self.assertEqual(self.assess('cbo','class',100),'Внимание')

    def test_missing_data_is_not_green_or_zero(self):
        self.assertEqual(self.assess('complexity','method',None),'Нет данных')
        self.assertEqual(self.assess('unknown_metric','entity',0),'Справочно')

    def test_failures_are_distinguished_from_fast_durations_and_scheduled_pauses(self):
        self.assertEqual(self.assess('count','conveyor_stage_seconds component=CHECK,result=error',1),'Критично')
        self.assertEqual(self.assess('p95','conveyor_stage_seconds component=CHECK,result=done',.1),'Норма')
        self.assertEqual(self.assess('p95','conveyor_retry_delay_seconds component=CHECK',100),'Нужен контекст')

    def test_one_percent_means_fraction_point_zero_one(self):
        self.assertEqual(self.assess('rate','api_5xx',.01),'Внимание')
        self.assertEqual(self.assess('rate','api_5xx',.011),'Критично')
        self.assertEqual(self.assess('rate','application_completed',1),'Норма')


if __name__=='__main__':unittest.main()
