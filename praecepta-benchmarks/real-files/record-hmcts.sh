#!/usr/bin/env bash
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0

# Runs HMCTS's own tests of its decision tables on Camunda 7, records every input and result, and gives Praecepta the
# same inputs. Unlike run.sh, it compiles and RUNS HMCTS'S TEST CODE on this machine: read README.md first.
#
#     praecepta-benchmarks/real-files/record-hmcts.sh [results directory]
#
# PRAECEPTA=<version> compares another Praecepta. SOURCES=<directory> reads clones that are already there.
# RECORDING=<directory> only replays recordings already made, and runs none of HMCTS's code.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "${1:-$here/target/results}"
results=$(cd "${1:-$here/target/results}" && pwd)
if [ -z "${SOURCES:-}" ]; then
  SOURCES=$here/target/sources
  mkdir -p "$SOURCES"
  "$here/sources.sh" "$SOURCES"
fi
mvnw=$here/../../mvnw
recording=${RECORDING:-$here/target/recording}
if [ -z "${RECORDING:-}" ]; then
  rm -rf "$recording"
  mkdir -p "$recording"
  : > "$results/hmcts-tests-run.txt"

  for clone in "$SOURCES"/hmcts/*/; do
    name=$(basename "$clone")
    work=$recording/$name
    mkdir -p "$work/java/io/github/brunopacheco1/praecepta/recorder" "$work/resources" "$work/test-resources"
    # a copy, so that the clone stays as HMCTS published it
    cp -R "$clone/src/test/java/." "$work/java/"
    cp -R "$clone/src/main/resources/." "$work/resources/"
    if [ -d "$clone/src/test/resources" ]; then cp -R "$clone/src/test/resources/." "$work/test-resources/"; fi
    # some tests read files by their path in the repository
    ln -s "$clone/src" "$work/src"
    # the few classes of the application that are not Spring's: the tests use its enums
    if [ -d "$clone/src/main/java" ]; then
      (cd "$clone/src/main/java" && find . -name '*.java' -exec grep -LE 'org\.springframework|io\.swagger' {} + || true) | while read -r file; do
        mkdir -p "$work/java/$(dirname "$file")"
        cp "$clone/src/main/java/$file" "$work/java/$file"
      done
    fi
    # the one change to the tests: they evaluate through the recorder
    { grep -rl 'evaluateDecisionTable(' "$work/java" || true; } | while read -r file; do
      perl -0pi -e 's/\bdmnEngine\s*\.\s*evaluateDecisionTable\(/io.github.brunopacheco1.praecepta.recorder.Recorder.evaluate(dmnEngine, /g' "$file"
    done
    cp "$here/recorder/Recorder.java" "$work/java/io/github/brunopacheco1/praecepta/recorder/"
    echo "$name: running its tests"
    "$mvnw" -B -f "$here/recorder/pom.xml" -Dwork="$work" -Drecording="$recording/$name.jsonl" test > "$recording/$name.log" 2>&1 \
      || echo "$name: its tests did not run, see $recording/$name.log"
    tests=$(grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' "$recording/$name.log" | tail -1 | sed 's/.*Tests run/Tests run/')
    printf '%s\t%s\t%s evaluations\n' "$name" "${tests:-did not run}" "$(cat "$recording/$name.jsonl" 2> /dev/null | wc -l | tr -d ' ')" \
      | tee -a "$results/hmcts-tests-run.txt"
  done
fi

"$mvnw" -q -B -f "$here/pom.xml" ${PRAECEPTA:+-Dpraecepta.version=$PRAECEPTA} compile \
  dependency:build-classpath -Dmdep.outputFile="$here/target/classpath.txt"
java -cp "$here/target/classes:$(cat "$here/target/classpath.txt")" io.github.brunopacheco1.praecepta.realfiles.CourtRecordings \
  "$SOURCES/hmcts" "$recording" > "$results/hmcts-tests.txt"
grep '^TOTAL' "$results/hmcts-tests.txt"
echo "Results: $results"
