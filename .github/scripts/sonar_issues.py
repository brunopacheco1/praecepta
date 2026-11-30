#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Fails a pull request that SonarCloud finds any open issue in (#193).

SonarCloud's quality gate ("Sonar way") passes new code with code smells as long as its maintainability rating
stays A. Praecepta keeps none: after the analysis, this lists the issues SonarCloud left open in the pull
request (bugs, vulnerabilities and code smells) as workflow annotations, and fails if there is one. An issue
that does not fit is marked "won't fix" or "false positive" in SonarCloud, with the reason; it is then resolved
and no longer counted. On main it only warns, so that an issue merged anyway shows without breaking the build.

Usage, from the repository root, after the analysis (the scanner waits for SonarCloud to process it):
  sonar_issues.py pull-request <number>
  sonar_issues.py branch <name>
The token, if any, is read from SONAR_TOKEN; the project is public, so reading its issues needs none.
"""
import json
import os
import sys
import urllib.parse
import urllib.request

API = "https://sonarcloud.io/api/issues/search"
PROJECT = "brunopacheco1_praecepta"
PAGE_SIZE = 100


def query(scope, name):
    """The search's parameters: the project's unresolved issues in a pull request or on a branch."""
    parameters = {"componentKeys": PROJECT, "resolved": "false", "ps": str(PAGE_SIZE)}
    parameters["pullRequest" if scope == "pull-request" else "branch"] = name
    return API + "?" + urllib.parse.urlencode(parameters)


def fetch(url, token=None):
    request = urllib.request.Request(url)
    if token:
        request.add_header("Authorization", "Bearer " + token)
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def path_of(issue):
    """The issue's file, from its component key (`project:path`)."""
    component = issue.get("component", "")
    return component.split(":", 1)[1] if ":" in component else component


def annotations(found, level):
    """A workflow command per issue, at its file and line."""
    lines = []
    for issue in found["issues"]:
        location = f"file={path_of(issue)}"
        if issue.get("line"):
            location += f",line={issue['line']}"
        lines.append(f"::{level} {location},title=SonarCloud {issue['rule']}::{issue['message']}")
    total = found.get("total", len(found["issues"]))
    if total > len(found["issues"]):
        lines.append(f"::{level} title=SonarCloud::{total - len(found['issues'])} more open issues; see SonarCloud")
    return lines


def main(arguments, token=None, fetcher=fetch):
    if len(arguments) != 2 or arguments[0] not in ("pull-request", "branch"):
        print(__doc__, file=sys.stderr)
        return 2
    scope, name = arguments
    found = fetcher(query(scope, name), token)
    strict = scope == "pull-request"
    for line in annotations(found, "error" if strict else "warning"):
        print(line)
    total = found.get("total", len(found["issues"]))
    print(f"SonarCloud: {total} open issue(s) in {scope} {name}")
    return 1 if strict and total > 0 else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:], os.environ.get("SONAR_TOKEN")))
