#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Tests of conformance_claim.py, and the check itself on the repository's claim and RESULTS.md, so a pull request
that changes the TCK results without the claim fails.

Usage, from the repository root: python3 -m unittest discover -s .github/scripts -p 'test_*.py'
"""
import unittest
from pathlib import Path

import conformance_claim

ROOT = Path(__file__).resolve().parents[2]
COMMIT = "22f109c37cb55d5ac9bc84feaa1bb51b156f76ba"
OTHER_COMMIT = "ce9dbb4" + "0" * 33


def results(counts="**3,514 of 3,541 result nodes pass (99.2 %).** Failed: 9. Not supported: 18.", commit=COMMIT):
    return f"""# DMN TCK results

Every model at commit
[`22f109c`](https://github.com/dmn-tck/tck/tree/{commit}).

{counts}
"""


def claim(counts="**3,514 of 3,541 result nodes pass (99.2 %).** Failed: 9. Not supported: 18.", commit=COMMIT):
    return f"""# DMN conformance

Judged at [`22f109c`](https://github.com/dmn-tck/tck/tree/{commit}).

## Conformance claim
- **The evidence.** Every model at the commit
  [`22f109c`](https://github.com/dmn-tck/tck/tree/{commit}).
  {counts}

## Open cases
Once at **1 of 2 result nodes pass (50.0 %).** Failed: 1. Not supported: 0., outside the claim, and at
[another commit](https://github.com/dmn-tck/tck/tree/{OTHER_COMMIT}).
"""


class ConformanceClaimTest(unittest.TestCase):

    def test_the_repository_claim_matches_results(self):
        found = conformance_claim.differences((ROOT / conformance_claim.CLAIM).read_text(encoding="utf-8"),
                                              (ROOT / conformance_claim.RESULTS).read_text(encoding="utf-8"))
        self.assertEqual([], found)

    def test_the_same_counts_and_commit_agree(self):
        self.assertEqual([], conformance_claim.differences(claim(), results()))

    def test_a_count_that_differs_is_named(self):
        run = results("**3,523 of 3,541 result nodes pass (99.5 %).** Failed: 0. Not supported: 18.")
        self.assertEqual(["passed: the claim says 3,514, RESULTS.md 3,523",
                          "percentage: the claim says 99.2, RESULTS.md 99.5",
                          "failed: the claim says 9, RESULTS.md 0"],
                         conformance_claim.differences(claim(), run))

    def test_another_kit_commit_is_named(self):
        self.assertEqual([f"kit commit: the claim says {COMMIT}, RESULTS.md {OTHER_COMMIT}"],
                         conformance_claim.differences(claim(), results(commit=OTHER_COMMIT)))

    def test_a_claim_without_counts_fails(self):
        document, run = claim(counts="Most result nodes pass."), results()
        with self.assertRaisesRegex(ValueError, "the conformance claim states the TCK's headline counts 0 times"):
            conformance_claim.differences(document, run)

    def test_a_document_without_the_claim_fails(self):
        document, run = results(), results()
        with self.assertRaisesRegex(ValueError, "no '## Conformance claim' section"):
            conformance_claim.differences(document, run)


if __name__ == "__main__":
    unittest.main()
