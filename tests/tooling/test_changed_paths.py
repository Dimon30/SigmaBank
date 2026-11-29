import importlib.util
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("changed_paths", ROOT / "scripts/ci/changed_paths.py")
changed_paths = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(changed_paths)


class ChangedPathsTest(unittest.TestCase):
    def test_docs_only_selects_docs_image_without_application_checks(self):
        result = changed_paths.classify(["docs/sales-referrals.md"])
        self.assertTrue(result["docs"])
        self.assertFalse(result["backend"])
        self.assertFalse(result["frontend"])
        self.assertFalse(result["api_integration"])
        self.assertFalse(result["browser_e2e"])
        self.assertEqual(result["service_images"], "docs")

    def test_api_source_selects_api_checks_and_api_image_only(self):
        result = changed_paths.classify(["backend/api/src/main/App.kt"])
        self.assertTrue(result["backend"])
        self.assertTrue(result["api_integration"])
        self.assertFalse(result["browser_e2e"])
        self.assertEqual(result["service_images"], "api")

    def test_common_backend_source_selects_both_backend_images(self):
        result = changed_paths.classify(["backend/fns-common/src/main/Shared.kt"])
        self.assertEqual(result["service_images"], "api,integration-mocks")

    def test_client_change_selects_only_client_image(self):
        result = changed_paths.classify(["frontend/client-web/src/App.tsx"])
        self.assertTrue(result["frontend"])
        self.assertTrue(result["browser_e2e"])
        self.assertEqual(result["service_images"], "client-web")
        self.assertFalse(result["bank_web"])

    def test_shared_frontend_selects_both_web_images(self):
        result = changed_paths.classify(["frontend/shared/src/api.ts"])
        self.assertEqual(result["service_images"], "client-web,bank-web")
        self.assertTrue(result["client_web"])
        self.assertTrue(result["bank_web"])

    def test_app_manifest_runs_its_license_check(self):
        result = changed_paths.classify(["frontend/client-web/package.json"])
        self.assertTrue(result["frontend_dependencies"])
        self.assertEqual(result["service_images"], "client-web")

    def test_compose_change_selects_all_deployment_contours(self):
        result = changed_paths.classify(["deploy/compose.production.yml"])
        self.assertEqual(result["service_images"], "api,integration-mocks,client-web,bank-web,document-backup,gateway,docs")
        self.assertTrue(result["api_integration"])
        self.assertTrue(result["browser_e2e"])

    def test_docs_build_inputs_select_docs_image(self):
        for path in ("README.md", "THIRD_PARTY_NOTICES.md", "docs-site/Dockerfile",
                     "docs-site/nginx.conf", "docs-site/docusaurus.config.ts"):
            with self.subTest(path=path):
                result = changed_paths.classify([path])
                self.assertTrue(result["docs"])
                self.assertEqual(result["service_images"], "docs")

    def test_force_all_selects_every_check(self):
        result = changed_paths.classify([], force_all=True)
        for key in ("backend", "frontend", "docs", "tooling", "api_integration", "browser_e2e"):
            self.assertTrue(result[key], key)


if __name__ == "__main__":
    unittest.main()
