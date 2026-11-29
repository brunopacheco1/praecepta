#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Tests of native_apps.py: which native test applications a pull request's changes build.

Usage, from the repository root: python3 -m unittest discover -s .github/scripts -p 'test_*.py'
"""
import contextlib
import io
import json
import unittest
from pathlib import Path

import native_apps

ALL = ["spring-boot4-app", "micronaut4-app", "micronaut5-app", "quarkus3-app", "quarkus4-app"]


def built(*paths):
    return [entry["app"] for entry in native_apps.changed_apps(list(paths))]


class NativeAppsTest(unittest.TestCase):

    def test_a_framework_module_builds_its_application_alone(self):
        self.assertEqual(["quarkus4-app"], built("praecepta-quarkus4/src/main/java/io/github/brunopacheco1/praecepta/quarkus4/A.java"))
        self.assertEqual(["quarkus4-app"], built("praecepta-quarkus4-deployment/pom.xml"))
        self.assertEqual(["quarkus3-app"], built("praecepta-quarkus3-deployment/src/main/java/A.java"))
        self.assertEqual(["micronaut5-app"], built("praecepta-micronaut5/src/main/java/A.java"))
        self.assertEqual(["spring-boot4-app"], built("praecepta-spring-boot4-starter/src/main/resources/META-INF/spring.factories"))

    def test_several_modules_build_their_applications_in_order(self):
        self.assertEqual(["spring-boot4-app", "micronaut4-app"],
                         built("praecepta-micronaut4/pom.xml", "praecepta-spring-boot4-starter/src/main/java/A.java"))

    def test_an_application_s_own_files_build_it(self):
        self.assertEqual(["micronaut4-app"], built("praecepta-native-tests/src/it/micronaut4-app/src/main/java/it/micronaut4app/Pricing.java"))
        self.assertEqual(["quarkus4-app"], built("praecepta-native-tests/src/it/quarkus4-app/invoker.properties"))

    def test_what_every_application_depends_on_builds_them_all(self):
        for path in ["pom.xml", "praecepta-integration/src/main/java/A.java", "praecepta-engine/src/main/resources/META-INF/x.json",
                     "praecepta-compiler/pom.xml", "praecepta-loader/src/main/java/A.java", "praecepta-maven-plugin/src/main/java/A.java",
                     "praecepta-native-tests/pom.xml",
                     "praecepta-native-tests/src/it/settings.xml", "praecepta-native-tests/src/it/new-app/pom.xml",
                     ".github/workflows/native-frameworks.yml", ".github/scripts/native_apps.py", ".mvn/maven.config",
                     ".github/actions/maven-cache/action.yml"]:
            with self.subTest(path=path):
                self.assertEqual(ALL, built(path))

    def test_tests_documentation_and_other_modules_build_none(self):
        self.assertEqual([], built("praecepta-quarkus4/src/test/java/A.java", "README.md", "docs/INTEGRATIONS.md",
                                   "praecepta-engine/src/main/java/A.java", "praecepta-gradle-plugin/pom.xml",
                                   ".github/workflows/build.yml"))

    def test_a_list_github_may_have_cut_short_builds_them_all(self):
        self.assertEqual(ALL, built(*(["README.md"] * native_apps.MAX_LISTED_FILES)))

    def test_each_application_has_its_jdk_and_distribution(self):
        entries = {entry["app"]: entry for entry in native_apps.every_app()}
        self.assertEqual(ALL, list(entries))
        self.assertEqual({"app": "micronaut4-app", "java": "21", "distribution": "graalvm-community"}, entries["micronaut4-app"])
        self.assertEqual({"app": "quarkus4-app", "java": "25", "distribution": "mandrel"}, entries["quarkus4-app"])

    def test_every_application_of_the_native_tests_is_listed(self):
        applications = Path(__file__).resolve().parents[2] / "praecepta-native-tests" / "src" / "it"
        self.assertEqual(sorted(ALL), sorted(path.name for path in applications.iterdir() if path.is_dir()))

    def test_main_prints_the_matrix(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            native_apps.main(["changed"], io.StringIO("praecepta-micronaut5/pom.xml\n\nREADME.md\n"))
        self.assertEqual([{"app": "micronaut5-app", "java": "25", "distribution": "graalvm-community"}], json.loads(out.getvalue()))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            native_apps.main(["all"], io.StringIO(""))
        self.assertEqual(ALL, [entry["app"] for entry in json.loads(out.getvalue())])


if __name__ == "__main__":
    unittest.main()
