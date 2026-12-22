#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""Runs a Maven build, and runs it once more if it failed because a download failed (#161).

Maven retries a request that fails on the network or gets 429 or 503 (.mvn/maven.config), but not one that
gets 404: to Maven, the artifact does not exist. Maven Central sometimes answers 404, for a few seconds, for
artifacts it has; the 0.12.0 release pull request failed so, on the BOMs of all three frameworks at once. Maven
also remembers the failure in the local repository (*.lastUpdated, resolver-status.properties) and does not
ask again, even in the next build.

So when a build fails and Maven's errors name an artifact it could not resolve, this forgets those failures and
runs the same build once more. When Maven Central's rate limit (429) is what failed it, which Maven has by then
waited out for minutes, that second run downloads from Google's mirror of Maven Central instead
(central_mirror_settings.xml, #238): the limit is on the runner's address, so asking Central again from the same
runner fails again. Only then, as the mirror may lag behind. A build that fails for any other reason, such as a test, is not run again, and
its exit status is returned unchanged. The errors of the test projects the invoker builds (logged with an
[INFO] prefix) count too: they have repositories of their own (*/target/it-repo).

Usage, from the repository root:
  retry_downloads.py mvn -B verify ...
"""
import os
import re
import subprocess
import sys
from pathlib import Path

# Maven's own messages for an artifact it could not get, on an [ERROR] line (an invoker build's, too)
DOWNLOAD_FAILURE = re.compile(
    r"\[ERROR\].*("
    r"Could not transfer artifact"
    r"|Could not find artifact"
    r"|Non-resolvable (?:import|parent) POM"
    r"|The following artifacts could not be resolved"
    r"|was not found in \S+ during a previous attempt"
    r"|Failed to read artifact descriptor"
    r")")

# Maven Central's rate limit, in the same messages
RATE_LIMIT = re.compile(r"status code: 429|Too Many Requests")

# the Maven Wrapper (mvnw) could not download Maven itself; it neither retries nor says why
WRAPPER_FAILURE = re.compile(r"^(?:wget|curl): Failed to fetch https://repo\.maven\.apache\.org/")

# global settings that send Maven Central's requests to the mirror. Global, not user settings (-s): Maven merges
# them with the settings a build has, such as those the invoker gives its test projects
MIRROR_SETTINGS = Path(__file__).resolve().parent / "central_mirror_settings.xml"
# the same mirror, for the Maven Wrapper, which still checks Maven's SHA-256 where its properties give one
MIRROR = "https://maven-central.storage-download.googleapis.com/maven2"

# what the resolver writes to remember that a download failed
FAILURE_RECORDS = ("*.lastUpdated", "resolver-status.properties")


def is_download_failure(line):
    """True if a line of Maven's output says that an artifact could not be resolved."""
    return DOWNLOAD_FAILURE.search(line) is not None or WRAPPER_FAILURE.search(line) is not None


def is_rate_limited(line):
    """True if a line of Maven's output says that Maven Central's rate limit kept it from an artifact, or may say so:
    the wrapper gives no reason."""
    return WRAPPER_FAILURE.search(line) is not None or (
        is_download_failure(line) and RATE_LIMIT.search(line) is not None)


def mirror_environment(environment):
    """The environment with the mirror in MAVEN_ARGS, which the Maven that the invoker starts reads too, and in the
    wrapper's own variable."""
    arguments = f"{environment.get('MAVEN_ARGS', '')} -gs {MIRROR_SETTINGS}".strip()
    return {**environment, "MAVEN_ARGS": arguments, "MVNW_REPOURL": MIRROR}


def run(command, environment=None):
    """Runs the command, copying its output as it comes; returns its exit status, whether a download failed, and
    whether one did because of the rate limit."""
    failed_download = False
    rate_limited = False
    with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=environment) as process:
        for raw in process.stdout:
            sys.stdout.buffer.write(raw)
            sys.stdout.buffer.flush()
            line = raw.decode("utf-8", errors="replace")
            failed_download = failed_download or is_download_failure(line)
            rate_limited = rate_limited or is_rate_limited(line)
    return process.returncode, failed_download, rate_limited


def local_repositories(root, home):
    """The local repositories a build resolves into: the user's, and those of the invoker's test projects."""
    repositories = [home / ".m2" / "repository"]
    repositories.extend(sorted(root.glob("*/target/it-repo")))
    return [repository for repository in repositories if repository.is_dir()]


def forget_failures(repositories):
    """Deletes the resolver's records of failed downloads, so the next build asks again; returns how many."""
    deleted = 0
    for repository in repositories:
        for pattern in FAILURE_RECORDS:
            for record in repository.rglob(pattern):
                record.unlink()
                deleted += 1
    return deleted


def main(command, root=None, home=None, runner=run):
    status, failed_download, rate_limited = runner(command, None)
    if status == 0 or not failed_download:
        return status
    deleted = forget_failures(local_repositories(root or Path.cwd(), home or Path.home()))
    source = "Google's mirror, as Maven Central limits this runner's requests" if rate_limited else "Maven Central"
    print(f"::warning title=Download failed::Maven could not download an artifact; running the build once more, "
          f"from {source} (forgot {deleted} recorded failures)", flush=True)
    return runner(command, mirror_environment(os.environ) if rate_limited else None)[0]


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1:]))
