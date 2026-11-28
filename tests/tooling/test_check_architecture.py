from support import ROOT
import unittest

from check_architecture import API, BANK, CHECKOUT, CONTRACT, CORE, DOCUMENT, violations


def report(*edges, cycles=()):
    return {'details': {'edges': [{'from': a, 'to': b} for a, b in edges], 'cycles': cycles, 'violations': []}}


class ArchitectureRulesTest(unittest.TestCase):
    def test_adapters_can_use_core_and_commands_can_read(self):
        self.assertEqual([], violations(report(
            (CORE + '.web', CORE + '.usecase'),
            (CORE + '.usecase', CORE + '.query'),
            (CORE + '.query', API + 'document'),
            (API + 'conveyor', CORE),
            (CORE, API + 'product'),
        )))

    def test_acyclic_reverse_dependencies_are_rejected(self):
        edges = [
            (CORE, CORE + '.query'),
            (API + 'document', CORE + '.usecase'),
            (API + 'assessment', API + 'document'),
            (API + 'company', API + 'auth'),
            (CORE + '.query', API + 'conveyor'),
            (API + 'assistant', CORE + '.web'),
        ]
        for edge in edges:
            with self.subTest(edge=edge):
                self.assertTrue(violations(report(edge)))

    def test_checkout_can_compose_existing_banking_and_referral_operations(self):
        for module in (CORE, CONTRACT, API + 'product', API + 'salesagent'):
            with self.subTest(module=module):
                self.assertEqual([], violations(report((CHECKOUT + '.usecase', module))))

    def test_banking_and_referral_packages_stay_independent_of_checkout(self):
        for source in (CORE + '.query', CONTRACT + '.signing', API + 'product', API + 'salesagent.web'):
            for target in (CHECKOUT, CHECKOUT + '.usecase'):
                with self.subTest(source=source, target=target):
                    self.assertTrue(violations(report((source, target))))

    def test_unrelated_package_cycles_are_rejected(self):
        self.assertTrue(violations(report(cycles=[['api:a', 'api:b']])))

    def test_bank_http_commands_and_read_models_have_allowed_directions(self):
        self.assertEqual([], violations(report(
            (BANK + '.web', BANK + '.usecase'),
            (BANK + '.web', BANK + '.query'),
            (BANK + '.usecase', BANK + '.query'),
            (BANK + '.usecase', BANK),
            (BANK + '.query', BANK),
            (BANK + '.query', CORE),
            (BANK + '.query', API + 'document'),
            (BANK, CORE),
            (API + 'assistant', BANK + '.query'),
        )))

    def test_bank_reverse_dependencies_are_rejected_without_a_cycle(self):
        edges = [
            (BANK, BANK + '.query'),
            (BANK, BANK + '.usecase'),
            (BANK + '.query', BANK + '.usecase'),
            (BANK + '.query', API + 'conveyor'),
            (CORE + '.query', BANK + '.query'),
            (CORE + '.query', BANK + '.usecase'),
            (API + 'assistant', BANK + '.usecase'),
            (API + 'document', BANK + '.query'),
            (API + 'document.model', CORE + '.query'),
            (API + 'assessment.query', BANK + '.query'),
            (API + 'assessment', BANK + '.usecase'),
            (API + 'contract', BANK + '.web'),
        ]
        for edge in edges:
            with self.subTest(edge=edge):
                self.assertTrue(violations(report(edge)))

    def test_existing_build_module_boundaries_are_preserved(self):
        data = report()
        data['details']['violations'] = [{'from': 'fns-common:x', 'to': CORE, 'rule': 'backend-module-boundaries'}]
        self.assertTrue(violations(data))

    def test_documents_can_be_read_without_access_to_upload_commands(self):
        self.assertEqual([], violations(report(
            (DOCUMENT + '.web', DOCUMENT + '.usecase'),
            (DOCUMENT + '.web', DOCUMENT + '.query'),
            (DOCUMENT + '.usecase', DOCUMENT + '.query'),
            (DOCUMENT + '.query', DOCUMENT),
            (DOCUMENT + '.usecase', DOCUMENT),
            (CORE + '.query', DOCUMENT + '.query'),
            (CORE + '.usecase', DOCUMENT + '.query'),
            (BANK + '.query', DOCUMENT + '.query'),
            (API + 'conveyor', DOCUMENT + '.query'),
        )))

    def test_document_layers_reject_reverse_dependencies(self):
        for edge in [
            (DOCUMENT, DOCUMENT + '.query'),
            (DOCUMENT, DOCUMENT + '.usecase'),
            (DOCUMENT + '.query', DOCUMENT + '.usecase'),
            (DOCUMENT + '.query', API + 'conveyor'),
            (CORE + '.query', DOCUMENT + '.usecase'),
            (CORE + '.usecase', DOCUMENT + '.usecase'),
            (BANK + '.query', DOCUMENT + '.usecase'),
            (API + 'conveyor', DOCUMENT + '.usecase'),
            (DOCUMENT + '.usecase', DOCUMENT + '.web'),
        ]:
            with self.subTest(edge=edge):
                self.assertTrue(violations(report(edge)))

    def test_contract_signing_and_disbursement_have_separate_callers(self):
        self.assertEqual([], violations(report(
            (CORE + '.web', CONTRACT + '.signing'),
            (CORE + '.web.client', CONTRACT + '.signing.internal'),
            (API + 'conveyor', CONTRACT + '.disbursement'),
            (API + 'conveyor.stages', CONTRACT + '.disbursement.internal'),
            (CONTRACT + '.signing', CONTRACT),
            (CONTRACT + '.disbursement', CONTRACT),
            (CONTRACT + '.signing', CORE),
            (CONTRACT + '.signing', CONTRACT + '.signing.internal'),
            (CONTRACT + '.disbursement', CONTRACT + '.disbursement.internal'),
            (CORE + '.query', CONTRACT),
            (BANK + '.query', CONTRACT),
        )))
        for source, target in [
            (CORE + '.web', '.disbursement'),
            (API + 'conveyor', '.signing'),
            (CONTRACT + '.signing', '.disbursement'),
            (CONTRACT + '.disbursement', '.signing'),
            (CORE + '.query', '.signing'),
            (BANK + '.query', '.disbursement'),
            (CONTRACT, '.signing'),
            (CONTRACT, '.disbursement'),
        ]:
            for suffix in ['', '.internal']:
                edge = source, CONTRACT + target + suffix
                with self.subTest(edge=edge):
                    self.assertTrue(violations(report(edge)))


if __name__ == '__main__':
    unittest.main()
