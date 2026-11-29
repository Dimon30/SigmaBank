#!/usr/bin/env python3
"""Select CI jobs and deploy image targets from changed repository paths."""

from __future__ import annotations

import json
import os
import subprocess
from pathlib import PurePosixPath

APP_IMAGES = ("api", "integration-mocks", "client-web", "bank-web", "document-backup", "gateway", "docs")


def under(path: str, *prefixes: str) -> bool:
    return any(path.startswith(prefix) for prefix in prefixes)


def classify(paths: list[str], force_all: bool = False) -> dict[str, str | bool]:
    changed = {PurePosixPath(path).as_posix() for path in paths if path}
    ci_rules_changed = any(
        path.startswith(".github/workflows/") or path.startswith("scripts/ci/")
        for path in changed
    )
    full = force_all or ci_rules_changed

    compose_changed = any(path in {"docker-compose.yml", "deploy/compose.production.yml"} for path in changed)
    backend_root_config = any(
        path in {"backend/settings.gradle.kts", "backend/build.gradle.kts", "backend/gradle.properties", "backend/gradlew", "backend/Dockerfile"}
        or under(path, "backend/gradle/")
        for path in changed
    )
    frontend_root_config = any(
        path in {"frontend/Dockerfile", "frontend/package.json", "frontend/pnpm-lock.yaml", "frontend/pnpm-workspace.yaml", "frontend/tsconfig.base.json", "frontend/.npmrc"}
        or under(path, "frontend/nginx/")
        for path in changed
    )
    frontend_dependencies = full or frontend_root_config or any(
        path.startswith("frontend/") and (
            path.endswith("/package.json") or path.endswith("/license-policy.json")
            or path in {"frontend/scripts/check-licenses.mjs"}
        )
        for path in changed
    )

    backend = full or backend_root_config or any(under(path, "backend/", "tests/backend/") for path in changed)
    frontend = full or frontend_root_config or any(
        under(path, "frontend/", "tests/frontend/", "tests/prototype/") for path in changed
    )
    docs = full or any(under(path, "docs/", "docs-site/") for path in changed) or any(
        path in {"README.md", "THIRD_PARTY_NOTICES.md", "LICENSE"} for path in changed
    )
    docs_dependencies = full or any(
        path in {"docs-site/package.json", "docs-site/pnpm-lock.yaml", "docs-site/license-policy.json"}
        for path in changed
    )
    tooling = full or any(under(path, "tests/tooling/", "tests/deploy/", "scripts/metrics/") for path in changed) or any(
        path in {"tests/run.py", "tests/config.py", "tests/config.json", "tests/requirements.txt", "Makefile", "scripts/backend_licenses.py"}
        for path in changed
    )

    deployment_config = compose_changed or any(
        path in {"backend/Dockerfile", "frontend/Dockerfile"}
        or under(path, "ops/document-backup/", "deploy/https/gateway/")
        for path in changed
    )
    api_integration = full or deployment_config or any(under(path, "backend/", "tests/api/", "docs/api/") for path in changed)
    browser_e2e = full or deployment_config or "tests/api/smoke.sh" in changed or any(
        under(path, "frontend/", "tests/e2e/") for path in changed
    )

    images: set[str] = set()
    if force_all or compose_changed:
        images.update(APP_IMAGES)
    else:
        if backend_root_config or any(under(path, "backend/fns-common/") for path in changed):
            images.update({"api", "integration-mocks"})
        if any(under(path, "backend/api/") for path in changed):
            images.add("api")
        if any(under(path, "backend/integration-mocks/") for path in changed):
            images.add("integration-mocks")
        if frontend_root_config or any(under(path, "frontend/shared/") for path in changed):
            images.update({"client-web", "bank-web"})
        if any(under(path, "frontend/client-web/") for path in changed):
            images.add("client-web")
        if any(under(path, "frontend/bank-web/") for path in changed):
            images.add("bank-web")
        if any(under(path, "ops/document-backup/") for path in changed):
            images.add("document-backup")
        if any(under(path, "deploy/https/gateway/") for path in changed):
            images.add("gateway")

    if docs:
        images.add("docs")

    # Full-stack verification is intentionally reserved for changes on main or an explicit release run.
    benchmark = any(under(path, "tests/load/") for path in changed)
    history_tests = full or "monitoring/compose.yml" in changed or any(
        under(path, "tests/monitoring/", "monitoring/history/") for path in changed
    )
    monitoring_images = "history" if force_all or any(under(path, "monitoring/history/") for path in changed) else "none"

    result: dict[str, str | bool] = {
        "backend": backend,
        "frontend": frontend,
        "docs": docs,
        "docs_dependencies": docs_dependencies,
        "tooling": tooling,
        "api_integration": api_integration,
        "browser_e2e": browser_e2e,
        "benchmark": benchmark,
        "history_tests": history_tests,
        "client_web": full or frontend_root_config or any(under(path, "frontend/shared/", "frontend/client-web/") for path in changed),
        "bank_web": full or frontend_root_config or any(under(path, "frontend/shared/", "frontend/bank-web/") for path in changed),
        "shared_web": full or frontend_root_config or any(under(path, "frontend/shared/") for path in changed),
        "frontend_units": full or any(under(path, "frontend/shared/", "tests/frontend/", "tests/prototype/") for path in changed),
        "frontend_dependencies": frontend_dependencies,
        "service_images": ",".join(name for name in APP_IMAGES if name in images) or "none",
        "monitoring_images": monitoring_images,
    }
    return result


def changed_paths() -> tuple[list[str], bool]:
    event_name = os.environ.get("GITHUB_EVENT_NAME", "")
    ref = os.environ.get("GITHUB_REF", "")
    if event_name == "workflow_dispatch" or ref.startswith("refs/tags/"):
        return [], True
    with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as event_file:
        event = json.load(event_file)
    if event_name == "pull_request":
        pull = event["pull_request"]
        revision = f"{pull['base']['sha']}...{pull['head']['sha']}"
    elif event_name == "push":
        base, head = event.get("before", ""), event.get("after", "")
        if not base or set(base) == {"0"} or not head or set(head) == {"0"}:
            return [], True
        revision = f"{base}..{head}"
    else:
        return [], True
    diff = subprocess.run(["git", "diff", "--name-only", "--diff-filter=ACMRTD", revision], check=True, capture_output=True, text=True)
    return diff.stdout.splitlines(), False


def main() -> None:
    paths, force_all = changed_paths()
    values = classify(paths, force_all)
    output = os.environ.get("GITHUB_OUTPUT")
    if output:
        with open(output, "a", encoding="utf-8") as stream:
            for name, value in values.items():
                stream.write(f"{name}={str(value).lower() if isinstance(value, bool) else value}\n")
    else:
        print(json.dumps(values, ensure_ascii=False, sort_keys=True))


if __name__ == "__main__":
    main()
