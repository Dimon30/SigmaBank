import unittest

from check_architecture import API, CORE, violations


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

    def test_existing_build_module_boundaries_are_preserved(self):
        data = report()
        data['details']['violations'] = [{'from': 'fns-common:x', 'to': CORE, 'rule': 'backend-module-boundaries'}]
        self.assertTrue(violations(data))


if __name__ == '__main__':
    unittest.main()
