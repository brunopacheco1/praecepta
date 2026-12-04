#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Checks that the DMN conformance claim states the DMN TCK results of the run (#215).

The claim (docs/DMN-CONFORMANCE.md, "Conformance claim") gives the TCK's counts and kit commit as
praecepta-tck/RESULTS.md gives them, which TckTest writes from the run and the build, with -Dtck.strict=true, keeps
in step with it. So the claim matches the run when it states the same headline counts and the same kit commit as
RESULTS.md. Fails, naming what differs, when it does not.

Usage, from the repository root: conformance_claim.py
"""
import re
import sys
from pathlib import Path

CLAIM = Path("docs/DMN-CONFORMANCE.md")
RESULTS = Path("praecepta-tck/RESULTS.md")
CLAIM_HEADING = "## Conformance claim"

# "**3,514 of 3,541 result nodes pass (99.2 %).** Failed: 9. Not supported: 18."
COUNTS = re.compile(
    r"\*\*([\d,]+) of ([\d,]+) result nodes pass \(([\d.]+) %\)\.\*\*\s+Failed: ([\d,]+)\.\s+Not supported: ([\d,]+)\.")
COMMIT = re.compile(r"github\.com/dmn-tck/tck/tree/([0-9a-f]{40})")
FIELDS = ("passed", "total", "percentage", "failed", "not supported")


def claim_section(document):
    """The text of the claim's section: from its heading to the next heading of the same level."""
    start = document.find(CLAIM_HEADING + "\n")
    if start < 0:
        raise ValueError(f"no '{CLAIM_HEADING}' section")
    end = document.find("\n## ", start + len(CLAIM_HEADING))
    return document[start:] if end < 0 else document[start:end]


def facts(text, where):
    """The headline counts and the kit commit a text states, each exactly once."""
    counts = COUNTS.findall(text)
    if len(counts) != 1:
        raise ValueError(f"{where} states the TCK's headline counts {len(counts)} times, not once")
    commits = set(COMMIT.findall(text))
    if len(commits) != 1:
        raise ValueError(f"{where} links {len(commits)} kit commits, not one")
    return dict(zip(FIELDS, counts[0])) | {"kit commit": commits.pop()}


def differences(claim_document, results_document):
    """What the claim states otherwise than RESULTS.md, one line each; empty when they agree."""
    claimed = facts(claim_section(claim_document), "the conformance claim")
    run = facts(results_document, "RESULTS.md")
    return [f"{key}: the claim says {claimed[key]}, RESULTS.md {run[key]}"
            for key in run if claimed[key] != run[key]]


def main():
    try:
        found = differences(CLAIM.read_text(encoding="utf-8"), RESULTS.read_text(encoding="utf-8"))
    except ValueError as error:
        found = [str(error)]
    for line in found:
        print(f"::error file={CLAIM}::{line}; update the conformance claim to the run's RESULTS.md")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
