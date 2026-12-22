#!/usr/bin/env python3
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
"""The framework versions CI tests the framework modules with (#165), read from Maven Central.

Each framework module supports one major line of its framework (GOVERNANCE.md, "What is supported"), and
framework-versions.yml tests it at the oldest version of the line it supports and at the latest, which
this script finds in the metadata of the framework's BOM. It also finds the majors that no module supports
yet, for which the workflow opens an issue: a new major gets a module of its own, not a version bump.

Usage:
  framework_versions.py latest GROUP:ARTIFACT MAJOR    the latest stable version of a major line
  framework_versions.py new-majors                      "<framework> <major>" for each stable major newer than
                                                        every major a module supports, one per line
"""
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ElementTree

CENTRAL = "https://repo.maven.apache.org/maven2"
# the mirror Maven Central lists (.meta/repository-metadata.xml there); its metadata may be some weeks old
MIRROR = "https://maven-central.storage-download.googleapis.com/maven2"
# a release: numbers only, as 4.2.0 or 3.40.1.2; no milestone, candidate or snapshot
STABLE = re.compile(r"^\d+(\.\d+)*$")

# the BOM of each framework, and the majors its modules support (keep in step with the modules)
FRAMEWORKS = {
    "Spring Boot": ("org.springframework.boot:spring-boot-dependencies", [4]),
    "Micronaut": ("io.micronaut.platform:micronaut-platform", [4, 5]),
    "Quarkus": ("io.quarkus:quarkus-bom", [3, 4]),
}


def versions(metadata):
    """The versions a maven-metadata.xml lists."""
    return [element.text.strip() for element in ElementTree.fromstring(metadata).iter("version") if element.text]


def key(version):
    return tuple(int(part) for part in version.split("."))


def stable(listed):
    return [version for version in listed if STABLE.match(version)]


def latest(listed, major):
    """The latest stable version of a major line, or None if it has none."""
    line = [version for version in stable(listed) if key(version)[0] == major]
    return max(line, key=key) if line else None


def new_majors(listed, supported):
    """The stable majors newer than every supported one, in order."""
    return sorted({key(version)[0] for version in stable(listed) if key(version)[0] > max(supported)})


def read(url):
    with urllib.request.urlopen(url, timeout=60) as response:  # noqa: S310 (a fixed https URL)
        return response.read()


def delay(error, attempt):
    """The seconds to wait before asking again: as Retry-After says, or 10, 20 and 40."""
    retry_after = error.headers.get("Retry-After") if error.headers else None
    return int(retry_after) if retry_after and retry_after.isdigit() else 10 * 2 ** attempt


def metadata(coordinates, attempts=4, wait=time.sleep):
    """The BOM's maven-metadata.xml, asked again after a 429 (Maven Central's rate limit) or a 5xx answer; then from
    the mirror (#238), as a runner's address stays over the limit for longer: a version that may not be the very
    latest rather than none."""
    group, artifact = coordinates.split(":")
    path = f"{group.replace('.', '/')}/{artifact}/maven-metadata.xml"
    for attempt in range(attempts):
        try:
            return read(f"{CENTRAL}/{path}")
        except urllib.error.HTTPError as e:
            if e.code != 429 and e.code < 500:
                raise
            if attempt < attempts - 1:
                wait(delay(e, attempt))
    print(f"::warning title=Maven Central::did not answer for {coordinates}, or limits this runner's requests; its "
          "versions are read from Google's mirror, which may lack the latest", file=sys.stderr)
    return read(f"{MIRROR}/{path}")


def main(args, fetch=metadata):
    if len(args) == 3 and args[0] == "latest":
        version = latest(versions(fetch(args[1])), int(args[2]))
        if version is None:
            print(f"{args[1]} has no stable version {args[2]}.x", file=sys.stderr)
            return 1
        print(version)
    elif args == ["new-majors"]:
        for framework, (coordinates, supported) in FRAMEWORKS.items():
            for major in new_majors(versions(fetch(coordinates)), supported):
                print(f"{framework} {major}")
    else:
        print(__doc__, file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
