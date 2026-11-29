#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Tests of api_changes.py on a made-up build tree with japicmp reports.

Usage, from the repository root: python3 -m unittest discover -s .github/scripts -p 'test_*.py'
"""
import tempfile
import unittest
from pathlib import Path

import api_changes

HEADER = "Comparing source compatibility of /runner/new.jar against /runner/old.jar\n"
UNCHANGED = HEADER + "No changes.\nSemantic versioning suggestion: 0.1.0\n"
COMPATIBLE = HEADER + "***  MODIFIED CLASS: PUBLIC a.B  (not serializable)\n\t+++  NEW METHOD: PUBLIC(+) void c()\n"
INCOMPATIBLE = HEADER + "***! MODIFIED CLASS: PUBLIC a.B  (not serializable)\n\t---! REMOVED METHOD: PUBLIC(-) void c()\n"


class ApiChangesTest(unittest.TestCase):

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.root = Path(self.directory.name)
        (self.root / "pom.xml").write_text("<project/>")

    def tearDown(self):
        self.directory.cleanup()

    def module(self, name, diff=None, incompatible=False):
        module = self.root / name
        module.mkdir()
        (module / "pom.xml").write_text("<project/>")
        if diff is not None:
            report = module / "target" / "japicmp"
            report.mkdir(parents=True)
            (report / "api-compatibility.diff").write_text(diff)
            (report / "api-compatibility.md").write_text("> Incompatible changes found while checking" if incompatible
                                                         else "> No incompatible changes found while checking")

    def test_each_module_with_a_report_is_listed_with_its_result(self):
        self.module("a-unchanged", UNCHANGED)
        self.module("b-compatible", COMPATIBLE)
        self.module("c-incompatible", INCOMPATIBLE, incompatible=True)
        self.module("d-never-published")

        found = api_changes.reports(self.root)

        self.assertEqual(["a-unchanged", "b-compatible", "c-incompatible"], [report.module for report in found])
        self.assertEqual([False, True, True], [report.changed for report in found])
        self.assertEqual([False, False, True], [report.incompatible for report in found])

    def test_the_summary_shows_the_changes_without_the_runner_s_paths(self):
        self.module("a-unchanged", UNCHANGED)
        self.module("c-incompatible", INCOMPATIBLE, incompatible=True)

        text = api_changes.summary(api_changes.reports(self.root), "note")

        self.assertIn("| `a-unchanged` | unchanged |", text)
        self.assertIn("| `c-incompatible` | incompatible changes |", text)
        self.assertIn("REMOVED METHOD: PUBLIC(-) void c()", text)
        self.assertNotIn("/runner/", text)
        self.assertNotIn("<code>a-unchanged</code>", text)

    def test_only_incompatible_changes_are_annotated(self):
        self.module("b-compatible", COMPATIBLE)
        self.module("c-incompatible", INCOMPATIBLE, incompatible=True)

        lines = api_changes.annotations(api_changes.reports(self.root))

        self.assertEqual(1, len(lines))
        self.assertTrue(lines[0].startswith("::warning title=API change::c-incompatible "))

    def test_a_build_without_reports_says_so(self):
        self.assertIn("No module has an API compatibility report.", api_changes.summary([], "note"))


if __name__ == "__main__":
    unittest.main()
