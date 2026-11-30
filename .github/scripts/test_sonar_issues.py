# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Tests of sonar_issues.py: a pull request with an open SonarCloud issue fails, main only warns."""
import contextlib
import io
import unittest
import urllib.parse

import sonar_issues

ISSUE = {"rule": "java:S1192", "component": "brunopacheco1_praecepta:praecepta-engine/src/main/java/A.java", "line": 12,
         "message": "Define a constant instead of duplicating this literal"}


def run(arguments, found):
    requested = []

    def fetcher(url, token):
        requested.append(url)
        return found

    output = io.StringIO()
    with contextlib.redirect_stdout(output):
        status = sonar_issues.main(arguments, fetcher=fetcher)
    return status, output.getvalue().splitlines(), requested


class SonarIssuesTest(unittest.TestCase):

    def test_a_pull_request_with_an_open_issue_fails_with_an_error_at_its_line(self):
        status, lines, requested = run(["pull-request", "207"], {"total": 1, "issues": [ISSUE]})

        self.assertEqual(1, status)
        self.assertEqual("::error file=praecepta-engine/src/main/java/A.java,line=12,title=SonarCloud java:S1192::"
                         "Define a constant instead of duplicating this literal", lines[0])
        parameters = urllib.parse.parse_qs(urllib.parse.urlparse(requested[0]).query)
        self.assertEqual(["207"], parameters["pullRequest"])
        self.assertEqual(["false"], parameters["resolved"])

    def test_a_pull_request_without_open_issues_passes(self):
        status, lines, _ = run(["pull-request", "207"], {"total": 0, "issues": []})

        self.assertEqual(0, status)
        self.assertEqual(["SonarCloud: 0 open issue(s) in pull-request 207"], lines)

    def test_main_only_warns(self):
        status, lines, requested = run(["branch", "main"], {"total": 1, "issues": [dict(ISSUE, line=None)]})

        self.assertEqual(0, status)
        self.assertTrue(lines[0].startswith("::warning file=praecepta-engine/src/main/java/A.java,title="))
        self.assertIn("branch=main", requested[0])

    def test_issues_beyond_the_first_page_are_counted(self):
        status, lines, _ = run(["pull-request", "1"], {"total": 101, "issues": [ISSUE]})

        self.assertEqual(1, status)
        self.assertIn("100 more open issues", lines[1])

    def test_a_wrong_usage_is_refused(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(2, sonar_issues.main(["tag", "x"], fetcher=None))


if __name__ == "__main__":
    unittest.main()
