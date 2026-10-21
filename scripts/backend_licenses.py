#!/usr/bin/env python3
"""Лицензии всех зависимостей сервера и симулятора — без сети и без плагинов Gradle.

Состав берётся из lock-файлов Gradle (конфигурация runtimeClasspath модулей api, integration-mocks
и fns-common), лицензии — из POM-файлов в кэше Gradle (~/.gradle/caches/modules-2), с учётом
родительских POM. Скрипт проверяет, что каждая лицензия из списка разрешённых, и вписывает таблицу
в THIRD_PARTY_NOTICES.md между маркерами backend-licenses.

Использование:
  python3 scripts/backend_licenses.py           # сформировать таблицу по POM и обновить THIRD_PARTY_NOTICES.md
  python3 scripts/backend_licenses.py --check   # CI: у каждой зависимости из lock-файлов есть строка
                                                # в THIRD_PARTY_NOTICES.md с разрешённой лицензией
Таблица формируется там, где POM-файлы есть в кэше Gradle (после сборки проекта). На CI Gradle берёт
метаданные .module и POM не скачивает, поэтому --check сверяет lock-файлы с таблицей из репозитория.
"""
import os
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
LOCKFILES = ["backend/api/gradle.lockfile", "backend/integration-mocks/gradle.lockfile", "backend/fns-common/gradle.lockfile"]
CACHE = pathlib.Path(os.environ.get("GRADLE_USER_HOME", pathlib.Path.home() / ".gradle")) / "caches" / "modules-2" / "files-2.1"
NOTICES = ROOT / "THIRD_PARTY_NOTICES.md"
START, END = "<!-- backend-licenses:start -->", "<!-- backend-licenses:end -->"

# Нормализация названий лицензий из POM к идентификаторам SPDX
PATTERNS = [
    (r"apache.*2|asl.*2|apache-2", "Apache-2.0"),
    (r"\bmit\b", "MIT"),
    (r"eclipse public license.*2|epl.*2", "EPL-2.0"),
    (r"eclipse public license.*1|epl.*1", "EPL-1.0"),
    (r"eclipse distribution license|edl", "BSD-3-Clause"),
    (r"bsd.*2|2-clause|simplified bsd", "BSD-2-Clause"),
    (r"bsd.*3|3-clause|new bsd|revised bsd|^bsd$|bsd license", "BSD-3-Clause"),
    (r"lesser general public license.*2\.1|lgpl.*2\.1", "LGPL-2.1"),
    (r"gnu general public license.*2.*classpath|gpl.*2.*classpath|classpath exception|gpl2 w/ cpe", "GPL-2.0-with-classpath-exception"),
    (r"common development and distribution license|cddl", "CDDL-1.1"),
    (r"public domain|cc0", "CC0-1.0"),
    (r"postgresql", "PostgreSQL"),
    (r"bouncy castle", "MIT"),
]
# Разрешено: пермиссивные лицензии. EPL/LGPL допустимы для библиотек при динамическом связывании
# (logback распространяется под EPL-1.0 или LGPL-2.1 на выбор), GPL с Classpath Exception — как у JDK.
# Артефакты, для которых Gradle хранит только JAR без POM: лицензия проверена вручную по первоисточнику
KNOWN = {
    "org.jetbrains:annotations": "Apache-2.0",  # github.com/JetBrains/java-annotations, LICENSE
}
ALLOWED = {"Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause", "EPL-1.0", "EPL-2.0", "LGPL-2.1",
           "GPL-2.0-with-classpath-exception", "CDDL-1.1", "CC0-1.0", "PostgreSQL"}


def dependencies():
    deps = set()
    for lock in LOCKFILES:
        for line in (ROOT / lock).read_text(encoding="utf-8").splitlines():
            if line.startswith("#") or "=" not in line:
                continue
            coord, configs = line.split("=", 1)
            if "runtimeClasspath" in configs.split(","):
                deps.add(tuple(coord.split(":")))
    return sorted(deps)


def pom(group, artifact, version):
    """Текст POM из кэша Gradle (без XML-парсера: в POM нужны только простые элементы)."""
    folder = CACHE / group / artifact / version
    if not folder.exists():
        return None
    found = list(folder.glob(f"*/{artifact}-{version}.pom"))
    if not found:
        return None
    xml = found[0].read_text(encoding="utf-8", errors="replace")
    return re.sub(r"<!--.*?-->", "", xml, flags=re.S)


def tag(xml, name):
    m = re.search(rf"<{name}>\s*(.*?)\s*</{name}>", xml, flags=re.S)
    return m.group(1).strip() if m else None


def licenses(group, artifact, version, depth=0):
    xml = pom(group, artifact, version)
    if xml is None or depth > 6:
        return []
    block = tag(xml, "licenses")
    if block:
        names = [tag(lic, "name") or tag(lic, "url") for lic in re.findall(r"<license>(.*?)</license>", block, flags=re.S)]
        names = [n for n in names if n]
        if names:
            return names
    parent = tag(xml, "parent")
    if parent:
        return licenses(tag(parent, "groupId"), tag(parent, "artifactId"), tag(parent, "version"), depth + 1)
    return []


def spdx(name):
    low = name.lower()
    for pattern, ident in PATTERNS:
        if re.search(pattern, low):
            return ident
    return name


def check_table():
    """Сверка lock-файлов с таблицей в THIRD_PARTY_NOTICES.md — без кэша Gradle и сети."""
    content = NOTICES.read_text(encoding="utf-8")
    if START not in content:
        print("В THIRD_PARTY_NOTICES.md нет таблицы лицензий сервера — запустите scripts/backend_licenses.py")
        sys.exit(1)
    block = content.split(START, 1)[1].split(END, 1)[0]
    table = {}
    for line in block.splitlines():
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) == 4 and cells[0] not in ("Группа", "---"):
            table[(cells[0], cells[1], cells[2])] = cells[3]
    problems = []
    deps = dependencies()
    for dep in deps:
        lic = table.get(dep)
        if lic is None:
            problems.append(f"{':'.join(dep)} — нет в таблице: обновите её скриптом scripts/backend_licenses.py")
        elif not any(part.strip() in ALLOWED for part in lic.split("/")):
            problems.append(f"{':'.join(dep)} — {lic}")
    if problems:
        print("Лицензии зависимостей сервера:")
        for p in problems:
            print("  " + p)
        sys.exit(1)
    print(f"Лицензии в порядке: {len(deps)} библиотек сервера, все в таблице THIRD_PARTY_NOTICES.md и из списка разрешённых.")


def main():
    if "--check" in sys.argv:
        check_table()
        return
    rows, problems = [], []
    for group, artifact, version in dependencies():
        names = licenses(group, artifact, version) or ([KNOWN[f"{group}:{artifact}"]] if f"{group}:{artifact}" in KNOWN else [])
        ids = sorted({spdx(n) for n in names})
        if not ids:
            problems.append(f"{group}:{artifact}:{version} — лицензия не найдена (нет POM в кэше Gradle?)")
        elif not any(i in ALLOWED for i in ids):
            problems.append(f"{group}:{artifact}:{version} — {', '.join(ids)}")
        rows.append((group, artifact, version, " / ".join(ids) or "?"))

    if problems:
        print("Лицензии вне списка разрешённых или не найдены:")
        for p in problems:
            print("  " + p)
        sys.exit(1)
    by_license = {}
    for row in rows:
        by_license.setdefault(row[3], 0)
        by_license[row[3]] += 1
    summary = ", ".join(f"{k} — {v}" for k, v in sorted(by_license.items(), key=lambda x: -x[1]))
    print(f"Лицензии в порядке: {len(rows)} библиотек ({summary}).")

    table = [START, "",
             f"Сформировано скриптом `scripts/backend_licenses.py` из lock-файлов Gradle (runtimeClasspath модулей api, "
             f"integration-mocks, fns-common) и POM-файлов: {len(rows)} библиотек. Сводка: {summary}.", "",
             "| Группа | Артефакт | Версия | Лицензия |", "|---|---|---|---|"]
    table += [f"| {g} | {a} | {v} | {lic} |" for g, a, v, lic in rows]
    table += ["", END]
    content = NOTICES.read_text(encoding="utf-8")
    if START in content:
        content = re.sub(re.escape(START) + ".*?" + re.escape(END), "\n".join(table), content, flags=re.S)
    else:
        content = content.rstrip("\n") + "\n\n## Сервер — полный перечень зависимостей\n\n" + "\n".join(table) + "\n"
    NOTICES.write_text(content, encoding="utf-8")
    print(f"{NOTICES.name} обновлён")


if __name__ == "__main__":
    main()
