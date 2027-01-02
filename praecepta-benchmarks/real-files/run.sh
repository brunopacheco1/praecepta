#!/usr/bin/env bash
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0

# Runs Praecepta on real DMN files that others publish, against the engines those files run on. See README.md.
#
#     praecepta-benchmarks/real-files/run.sh [results directory]
#
# PRAECEPTA=<version> runs another version than the one pom.xml names. JOBS limits how many of HMCTS's
# repositories are compared at once (4).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
results=${1:-$here/target/results}
sources=$here/target/sources
mkdir -p "$results" "$sources"
results=$(cd "$results" && pwd)

"$here/sources.sh" "$sources"

"$here/../../mvnw" -q -B -f "$here/pom.xml" ${PRAECEPTA:+-Dpraecepta.version=$PRAECEPTA} compile \
  dependency:build-classpath -Dmdep.outputFile="$here/target/classpath.txt"
classpath=$here/target/classes:$(cat "$here/target/classpath.txt")
package=io.github.brunopacheco1.praecepta.realfiles

# the jurisdictions side by side: Camunda takes most of the time
pids=()
for clone in "$sources"/hmcts/*/; do
  java -Xmx1g -cp "$classpath" $package.CourtTables "$clone" > "$here/target/$(basename "$clone").txt" &
  pids+=($!)
  if [ ${#pids[@]} -ge "${JOBS:-4}" ]; then
    wait "${pids[0]}"
    pids=("${pids[@]:1}")
  fi
done
java -cp "$classpath" $package.BenefitModels "$sources/CodeForPhilly/benefit-decision-toolkit/library-api" > "$results/philadelphia.txt" &
pids+=($!)
for pid in "${pids[@]}"; do
  wait "$pid"
done
(cd "$here/target" && cat civil-wa*.txt et-wa*.txt finrem*.txt fpl-wa*.txt ia-task*.txt prl-wa*.txt sscs*.txt st-wa*.txt) > "$results/hmcts.txt"
awk -F'\t' '$1 == "TOTAL" { order[$2] = order[$2] ? order[$2] : ++n; sum[$2] += $3 }
  END { for (k in order) name[order[k]] = k; print "HMCTS"; for (i = 1; i <= n; i++) printf "  %s: %d\n", name[i], sum[name[i]] }' \
  "$results/hmcts.txt" | tee "$results/summary.txt"
awk -F'\t' '$1 == "NEEDS" { sum[$2] += $3 } END { for (k in sum) printf "%d\t%s\n", sum[k], k }' "$results/hmcts.txt" | sort -rn \
  | awk -F'\t' 'BEGIN { print "What the converter changed, and in how many of the files" } { printf "  %s: %d\n", $2, $1 }' | tee -a "$results/summary.txt"
awk -F'\t' 'BEGIN { print "Philadelphia" } $1 == "TOTAL" { printf "  %s: %s\n", $2, $3 }' "$results/philadelphia.txt" | tee -a "$results/summary.txt"
