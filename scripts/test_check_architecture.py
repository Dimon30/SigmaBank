import unittest

from check_architecture import API, BANK, CORE, violations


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


if __name__ == '__main__':
    unittest.main()
