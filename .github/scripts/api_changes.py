#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Sums up the API compatibility reports of a build (#159), for the CI job summary.

After `mvn verify`, every published module that the baseline release had has a japicmp report under
target/japicmp (the plugin's execution in the root POM): api-compatibility.diff, the changes as text, and
api-compatibility.md, whose summary says whether any of them is incompatible. Until 1.0 the build only
reports them; CI shows them here so that a pull request's API changes are seen and noted in the changelog.

Usage, from the repository root:
  api_changes.py summary        Markdown for $GITHUB_STEP_SUMMARY: each module's result, and its changes
  api_changes.py annotations    a ::warning:: workflow command for each module with incompatible changes
"""
import sys
from dataclasses import dataclass
from pathlib import Path

from published_modules import module_directories

REPORT = Path("target") / "japicmp"
DIFF = "api-compatibility.diff"
MARKDOWN = "api-compatibility.md"
INCOMPATIBLE = "Incompatible changes found"


@dataclass(frozen=True)
class Report:
    module: str
    diff: str
    incompatible: bool

    @property
    def changed(self):
        """Whether the module's API changed: japicmp writes a header line, then "No changes." if none did."""
        return "No changes." not in self.diff.splitlines()[1:]


def reports(root):
    """The report of each module that has one, in the order of the module directories."""
    found = []
    for module in module_directories(root):
        directory = module / REPORT
        if (directory / DIFF).is_file():
            diff = (directory / DIFF).read_text(encoding="utf-8")
            markdown = directory / MARKDOWN
            incompatible = markdown.is_file() and INCOMPATIBLE in markdown.read_text(encoding="utf-8")
            found.append(Report(module.name if module != root else root.name, diff, incompatible))
    return found


def verdict(report):
    """How a module's API changed, in a word or two."""
    if report.incompatible:
        return "incompatible changes"
    if report.changed:
        return "compatible changes"
    return "unchanged"


def summary(found, baseline_note):
    lines = ["## API changes", "", baseline_note, ""]
    if not found:
        return "\n".join(lines + ["No module has an API compatibility report.", ""])
    lines += ["| Module | API |", "|---|---|"]
    for report in found:
        lines.append(f"| `{report.module}` | {verdict(report)} |")
    lines.append("")
    for report in (report for report in found if report.changed):
        # the header line names the jars by their paths on the runner, which say nothing here
        body = "\n".join(report.diff.splitlines()[1:]).strip()
        lines += [f"<details><summary><code>{report.module}</code></summary>", "", "```", body, "```", "", "</details>", ""]
    return "\n".join(lines)


def annotations(found):
    return [f"::warning title=API change::{report.module} has changes that are incompatible with the baseline release; "
            "note them in CHANGELOG.md (see the job summary)" for report in found if report.incompatible]


def main(args):
    root = Path.cwd()
    found = reports(root)
    if args == ["summary"]:
        print(summary(found, "Each published module compared with the release `praecepta.api.baseline` names (root `pom.xml`)."))
    elif args == ["annotations"]:
        for line in annotations(found):
            print(line)
    else:
        print(__doc__, file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
