#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Tests of framework_versions.py on made-up Maven metadata, without the network.

Usage, from the repository root: python3 -m unittest discover -s .github/scripts -p 'test_*.py'
"""
import contextlib
import io
import unittest

import framework_versions


def metadata(*listed):
    entries = "".join(f"<version>{version}</version>" for version in listed)
    return f"<metadata><versioning><versions>{entries}</versions></versioning></metadata>".encode()


QUARKUS = metadata("3.9.0", "3.40.0", "3.40.1.2", "3.40.10", "3.41.0.CR1", "4.0.0.Beta1", "4.0.0", "4.0.1")


class FrameworkVersionsTest(unittest.TestCase):

    def test_the_latest_of_a_line_is_its_highest_stable_version_by_number(self):
        listed = framework_versions.versions(QUARKUS)
        self.assertEqual("3.40.10", framework_versions.latest(listed, 3))
        self.assertEqual("4.0.1", framework_versions.latest(listed, 4))
        self.assertIsNone(framework_versions.latest(listed, 5))

    def test_a_major_with_only_previews_is_not_new(self):
        listed = framework_versions.versions(metadata("4.2.0", "5.0.0-M1", "5.0.0-RC2"))
        self.assertEqual([], framework_versions.new_majors(listed, [4]))
        listed = framework_versions.versions(metadata("4.2.0", "5.0.0", "6.0.0"))
        self.assertEqual([5, 6], framework_versions.new_majors(listed, [4]))

    def test_a_major_a_module_supports_is_not_new(self):
        self.assertEqual([], framework_versions.new_majors(framework_versions.versions(QUARKUS), [3, 4]))

    def test_the_command_line_prints_the_latest_version_and_the_new_majors(self):
        def fetch(coordinates):
            return {"io.quarkus:quarkus-bom": QUARKUS,
                    "org.springframework.boot:spring-boot-dependencies": metadata("4.2.0", "5.0.0"),
                    "io.micronaut.platform:micronaut-platform": metadata("4.10.25", "5.2.8")}[coordinates]

        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(0, framework_versions.main(["latest", "io.quarkus:quarkus-bom", "3"], fetch))
            self.assertEqual(0, framework_versions.main(["new-majors"], fetch))
        self.assertEqual("3.40.10\nSpring Boot 5\n", out.getvalue())

    def test_a_line_without_a_release_is_an_error(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(1, framework_versions.main(["latest", "io.quarkus:quarkus-bom", "9"], lambda coordinates: QUARKUS))


if __name__ == "__main__":
    unittest.main()
