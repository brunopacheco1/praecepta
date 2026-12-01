#!/usr/bin/env bash
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
#
# Runs the benchmark matrix (Praecepta, Camunda and Drools) and writes every raw result, the machine
# and versions it ran on, and a summary into one directory. To audit a run, it also keeps every log,
# the SHA-256 of the jar it ran, and each command line (commands.txt).
#
#   praecepta-benchmarks/run-benchmarks.sh [full|quick] [output directory]
#
# full  (default) every suite, 3 forks: about 3 hours. For publishing: use a quiet machine on
#       mains power, with nothing else running.
# quick a few tables, 1 short fork: about 20 minutes. For spotting large regressions, e.g. in CI.
#
# SUITES=features,graph runs only the suites it names, separated by commas; by default every suite runs:
#   footprint scale columns policies nomatch graph features tails throughput build first-decision
#
# Build first: mvn -pl praecepta-benchmarks -am package -DskipTests
# The java on the PATH (or $JAVA) runs the benchmarks; its version is recorded.
set -euo pipefail

profile=${1:-full}
root=$(cd "$(dirname "$0")/.." && pwd)
jar=$root/praecepta-benchmarks/target/benchmarks.jar
java=${JAVA:-java}
[ -f "$jar" ] || { echo "No $jar: build it first (see the header of this script)" >&2; exit 1; }

cpu=$(sysctl -n machdep.cpu.brand_string 2>/dev/null || sed -n 's/^model name[[:space:]]*: //p' /proc/cpuinfo | head -n 1)
slug=$(printf '%s' "$cpu" | tr '[:upper:]' '[:lower:]' | sed -E 's/\((r|tm)\)//g; s/ cpu|@.*//g; s/[^a-z0-9]+/-/g; s/^-+|-+$//g')
out=${2:-$root/praecepta-benchmarks/results/$(date +%Y-%m-%d)-$slug-$profile}

case "$profile" in
  full)
    runs=(-f 3 -wi 5 -w 2s -i 5 -r 3s)
    scale=real,synthetic-10,synthetic-100,synthetic-1000,synthetic-10000,mixed-10,mixed-100,mixed-1000,mixed-10000,lookup-1000,lookup-10000
    columns=synthetic-1000x5,synthetic-1000x20,mixed-1000x6,mixed-1000x18
    policies=mixed-1000-first,mixed-1000-priority,mixed-1000-ruleorder,unique-1000
    nomatch=synthetic-1000,mixed-100,mixed-1000,unique-1000
    tails=real,mixed-1000,unique-1000
    throughput=real,mixed-1000
    threads=(1 4 8)
    lifecycle=real,mixed-100,mixed-1000
    first_forks=10
    features=bkm,context,relation,lists,strings,dates,boxed
    ;;
  quick)
    runs=(-f 1 -wi 2 -w 1s -i 3 -r 1s)
    scale=real,synthetic-1000,mixed-1000
    columns=
    policies=mixed-1000-first,unique-1000
    nomatch=mixed-1000
    tails=mixed-1000
    throughput=real
    threads=(1 4)
    lifecycle=real
    first_forks=3
    features=bkm,context,relation,lists,strings,dates,boxed
    ;;
  *)
    echo "Unknown profile '$profile': use full or quick" >&2
    exit 1
    ;;
esac
engines=praecepta,camunda,drools
all_suites=footprint,scale,columns,policies,nomatch,graph,features,tails,throughput,build,first-decision
suites=${SUITES:-$all_suites}
for suite in ${suites//,/ }; do
  [[ ",$all_suites," == *",$suite,"* ]] || { echo "Unknown suite '$suite': use some of $all_suites" >&2; exit 1; }
done
mkdir -p "$out"

# whether the run includes a suite
wanted() {
  [[ ",$suites," == *",$1,"* ]]
}

# appends a command line to commands.txt, exactly as run, with the repository root left out
record() {
  { printf '%q ' "$@"; echo; } | sed "s:$root/::g" >> "$out/commands.txt"
}

jmh() {
  local suite=$1
  shift
  local command=("$java" -jar "$jar" -foe true -rf json -rff "$out/$suite.json" "$@")
  echo "== $suite: $*"
  record "${command[@]}"
  "${command[@]}" > "$out/$suite.log" 2>&1 || { echo "$suite failed: see $out/$suite.log" >&2; exit 1; }
}

sha256() {
  { sha256sum "$1" 2>/dev/null || shasum -a 256 "$1"; } | cut -d ' ' -f 1
}

property() {
  sed -n "s:.*<$1>\(.*\)</$1>.*:\1:p" "$root/pom.xml" "$root/praecepta-benchmarks/pom.xml" | head -n 1
}

{
  echo "date: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "profile: $profile (${runs[*]})"
  [ -z "${SUITES:-}" ] || echo "suites: $SUITES"
  echo "commit: $(git -C "$root" rev-parse --short HEAD)$(git -C "$root" diff --quiet HEAD -- . || echo ' (with uncommitted changes)')"
  echo "cpu: $cpu"
  if [ "$(uname)" = Darwin ]; then
    echo "cores: $(sysctl -n hw.ncpu) ($(sysctl -n hw.perflevel0.physicalcpu 2>/dev/null || echo '?') performance)"
    echo "memory: $(( $(sysctl -n hw.memsize) / 1073741824 )) GiB"
    echo "os: macOS $(sw_vers -productVersion)"
  else
    echo "cores: $(nproc)"
    echo "memory: $(awk '/MemTotal/ {printf "%d GiB", $2 / 1048576}' /proc/meminfo)"
    echo "os: $(uname -sr)"
  fi
  echo "java: $("$java" -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.runtime.version = //p') ($("$java" -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.vm.name = //p'))"
  echo "praecepta: $(sed -n 's:^    <version>\(.*\)</version>:\1:p' "$root/pom.xml" | head -n 1)"
  echo "camunda dmn-scala: $(property camunda-dmn.version)"
  echo "drools (kie-dmn-core): $(property kie.version)"
  echo "jmh: $(property jmh.version)"
  echo "benchmarks.jar sha256: $(sha256 "$jar")"
} > "$out/environment.txt"
cat "$out/environment.txt"
: > "$out/commands.txt"

# one fresh JVM per engine and table; the whole output goes to footprint.log, the measured row to
# footprint.txt, and a failure is reported in both
if wanted footprint; then
  echo "== footprint"
  printf '%-10s %-20s %14s %10s\n' engine table "retained heap" build > "$out/footprint.txt"
  : > "$out/footprint.log"
  for table in ${scale//,/ } ${columns//,/ } ${policies//,/ }; do
    for engine in ${engines//,/ }; do
      command=("$java" -Xmx6g -cp "$jar" io.github.brunopacheco1.praecepta.benchmarks.FootprintReport "$engine" "$table")
      record "${command[@]}"
      echo "== $engine $table" >> "$out/footprint.log"
      status=0
      "${command[@]}" > "$out/footprint.row" 2>&1 || status=$?
      cat "$out/footprint.row" >> "$out/footprint.log"
      row=$(awk -v engine="$engine" -v table="$table" '$1 == engine && $2 == table' "$out/footprint.row")
      if [ "$status" -ne 0 ] || [ -z "$row" ]; then
        echo "footprint of $engine on $table failed (exit $status): see $out/footprint.log" >&2
        row=$(printf '%-10s %-20s %14s %10s' "$engine" "$table" "failed" "-")
      fi
      echo "$row" >> "$out/footprint.txt"
    done
  done
  rm -f "$out/footprint.row"
fi

# latency on one thread, with the memory allocated per decision
! wanted scale || jmh scale EvaluationBenchmark "${runs[@]}" -prof gc -p engine=$engines -p table=$scale
[ -z "$columns" ] || ! wanted columns || jmh columns EvaluationBenchmark "${runs[@]}" -prof gc -p engine=$engines -p table=$columns
! wanted policies || jmh policies EvaluationBenchmark "${runs[@]}" -prof gc -p engine=$engines -p table=$policies
! wanted nomatch || jmh nomatch EvaluationBenchmark "${runs[@]}" -prof gc -p engine=$engines -p table=$nomatch -p workload=nomatch
# one decision of a decision requirement graph
! wanted graph || jmh graph GraphBenchmark "${runs[@]}" -prof gc -p engine=$engines
# one decision of each model of decision logic beyond a table, on the engines that can evaluate it
if wanted features; then
  for model in ${features//,/ }; do
    supported=$("$java" -cp "$jar" io.github.brunopacheco1.praecepta.benchmarks.FeatureModel "$model")
    jmh "features-$model" FeatureBenchmark "${runs[@]}" -prof gc -p model="$model" -p engine="$supported"
  done
fi
# latency distribution
! wanted tails || jmh tails EvaluationBenchmark "${runs[@]}" -bm sample -tu us -p engine=$engines -p table=$tails
# one engine shared by several threads
if wanted throughput; then
  for t in "${threads[@]}"; do
    jmh "throughput-$t" ThroughputBenchmark "${runs[@]}" -t "$t" -p engine=$engines -p table=$throughput
  done
fi
# reading the DMN and building the engine, warm and in a fresh JVM
! wanted build || jmh build LifecycleBenchmark -p engine=$engines -p table=$lifecycle
if wanted first-decision; then
  fixtures=("$java" -cp "$jar" io.github.brunopacheco1.praecepta.benchmarks.FirstDecisionFixtures "$out/fixtures" ${lifecycle//,/ })
  record "${fixtures[@]}"
  "${fixtures[@]}"
  jmh first-decision FirstDecisionBenchmark -f "$first_forks" -jvmArgsAppend "-Dpraecepta.fixtures=$out/fixtures" \
    -p engine=$engines -p table=$lifecycle
  rm -rf "$out/fixtures"
fi

python3 "$root/praecepta-benchmarks/summarise.py" "$out"
echo "Results: $out"
