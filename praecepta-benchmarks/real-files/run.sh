#!/usr/bin/env bash
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0

# Runs Praecepta on real DMN files that others publish, against the engines those files run on. See README.md.
#
#     praecepta-benchmarks/real-files/run.sh [results directory]
#
# PRAECEPTA=0.18.0-SNAPSHOT runs another version, such as one installed locally. JOBS limits how many of HMCTS's
# repositories are compared at once (4).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
results=${1:-$here/target/results}
sources=$here/target/sources
mkdir -p "$results" "$sources"
results=$(cd "$results" && pwd)

# owner/repository and the commit to read
pinned='hmcts/civil-wa-task-configuration e518d234e5d4eb0ed875016e11fa3a13254e3566
hmcts/et-wa-task-configuration fa182449b8ef501c95e1f00137965994d835c4c3
hmcts/finrem-task-configuration faff0d052c741493decb0cecb37cf8c6a2e1aabc
hmcts/fpl-wa-task-configuration 2f86131e38260e8071ea79e46f8ac47288a19ddf
hmcts/ia-task-configuration 388925f6baf7196d03e997bae598b435286a5a57
hmcts/prl-wa-task-configuration 2e96d8929fc088ffd7103fc88b633aac064bf38c
hmcts/sscs-task-configuration 42bd3da11c15ecc912cc7419f96b580d06a5b720
hmcts/st-wa-task-configuration 4ca649d4ac0db504d105d07f2ea3b90ccd2aacca
CodeForPhilly/benefit-decision-toolkit 9e64a3f54369412d198b05e2fb570471828b7c9f'
while read -r repository commit; do
  clone=$sources/$repository
  if [ ! -d "$clone/.git" ]; then
    git init -q "$clone"
    git -C "$clone" remote add origin "https://github.com/$repository"
  fi
  git -C "$clone" cat-file -e "$commit^{commit}" 2> /dev/null || git -C "$clone" fetch -q --depth 1 origin "$commit"
  git -C "$clone" checkout -q "$commit"
done <<< "$pinned"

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
awk -F'\t' 'BEGIN { print "Philadelphia" } $1 == "TOTAL" { printf "  %s: %s\n", $2, $3 }' "$results/philadelphia.txt" | tee -a "$results/summary.txt"
