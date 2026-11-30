#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Which test applications of praecepta-native-tests the Native frameworks workflow builds natively.

A native build takes minutes. A pull request builds the applications its changes concern: a framework module's,
or an application's own files, build that application; what every application depends on (the engine's native-image
metadata, the compiler, the loader, the Maven plugin, the integration core, their POMs, the parent POM, the native tests' build, the
workflow's tooling) builds them all. Pushes to main, the weekly run and a manual run build them all.

Each application is built once, on GraalVM for the higher of Java 21 and its framework's own baseline
(GOVERNANCE.md, "What is supported"), with the distribution it needs.

Usage, from the repository root:
  native_apps.py all              every application, as the JSON list of a matrix's include
  native_apps.py changed          those a pull request needs, from its changed files, one path per line on stdin
"""
import json
import sys

DEFAULT_DISTRIBUTION = "graalvm-community"
ROOT_POM = "pom.xml"

# each application: the JDK it builds on, its GraalVM distribution, and the modules it tests
APPS = {
    "spring-boot4-app": {"java": "25", "modules": ["praecepta-spring-boot4-starter"]},
    "micronaut4-app": {"java": "21", "modules": ["praecepta-micronaut4"]},
    # Micronaut 5 needs Java 25
    "micronaut5-app": {"java": "25", "modules": ["praecepta-micronaut5"]},
    # Quarkus 3.40 refuses GraalVM for JDK 21
    "quarkus3-app": {"java": "25", "modules": ["praecepta-quarkus3", "praecepta-quarkus3-deployment"]},
    # Quarkus 4.0 refuses a GraalVM older than 25.0.4, and GraalVM Community for JDK 25 installs 25.0.2; Mandrel, the
    # distribution Quarkus recommends, is up to date
    "quarkus4-app": {"java": "25", "distribution": "mandrel",
                     "modules": ["praecepta-quarkus4", "praecepta-quarkus4-deployment"]},
}

# what every application depends on: a path that starts with one of these builds them all
SHARED = (
    "praecepta-engine/src/main/resources/",  # the engine's native-image metadata
    "praecepta-engine/pom.xml",
    "praecepta-compiler/src/main/",  # what the Quarkus build compiles its CSV table with, and the integration core's
    "praecepta-compiler/pom.xml",
    "praecepta-loader/src/main/",
    "praecepta-loader/pom.xml",
    "praecepta-maven-plugin/src/main/",  # what compiles each application's typed decisions (#191)
    "praecepta-maven-plugin/pom.xml",
    "praecepta-integration/src/main/",
    "praecepta-integration/pom.xml",
    ROOT_POM,  # the framework versions
    ".mvn/maven.config",
    ".github/workflows/native-frameworks.yml",
    ".github/actions/maven-cache/",
    ".github/scripts/retry_downloads.py",
    ".github/scripts/native_apps.py",
)

NATIVE_TESTS = "praecepta-native-tests/"
APPLICATIONS = NATIVE_TESTS + "src/it/"

# GitHub lists at most this many files of a pull request: at that many, some may be missing, so all are built
MAX_LISTED_FILES = 3000


def entry(app):
    """The matrix entry of an application."""
    spec = APPS[app]
    return {"app": app, "java": spec["java"], "distribution": spec.get("distribution", DEFAULT_DISTRIBUTION)}


def every_app():
    return [entry(app) for app in APPS]


def apps_for(path):
    """The applications a changed file concerns: one, all of them, or none."""
    if path == ROOT_POM or any(path.startswith(shared) for shared in SHARED if shared != ROOT_POM):
        return set(APPS)
    if path.startswith(APPLICATIONS):
        app = path[len(APPLICATIONS):].split("/", 1)[0]
        return {app} if app in APPS else set(APPS)  # the invoker's settings.xml, or a new application
    if path.startswith(NATIVE_TESTS):
        return set(APPS)  # the native tests' own build
    module, _, rest = path.partition("/")
    if rest.startswith("src/main/") or rest == ROOT_POM:
        return {app for app, spec in APPS.items() if module in spec["modules"]}
    return set()  # tests, documentation, other modules


def changed_apps(paths):
    """The applications a pull request's changed files need, in the order of APPS."""
    if len(paths) >= MAX_LISTED_FILES:
        return every_app()
    needed = set()
    for path in paths:
        needed |= apps_for(path)
    return [entry(app) for app in APPS if app in needed]


def main(args, stdin):
    if args == ["all"]:
        apps = every_app()
    elif args == ["changed"]:
        apps = changed_apps([line.strip() for line in stdin if line.strip()])
    else:
        sys.exit(__doc__)
    print(json.dumps(apps, separators=(",", ":")))


if __name__ == "__main__":
    main(sys.argv[1:], sys.stdin)
