#!/usr/bin/env bash
# SPDX-FileCopyrightText: Bruno Pacheco
#
# SPDX-License-Identifier: Apache-2.0
#
# Runs the benchmark matrix (Praecepta, Camunda and Drools) and writes every raw result, the machine
# and versions it ran on, and a summary into one directory. To audit a run, it also keeps every log,
# the SHA-256 of the jar it ran, and each command line (commands.txt).
#
#   praecepta-benchmarks/run-benchmarks.sh [full|quick|smoke] [output directory]
#
# full  (default) every suite, 3 forks: about 3.5 hours. For publishing: use a quiet machine on
#       mains power, with nothing else running.
# quick a few tables, 1 short fork: about 25 minutes. For spotting large regressions, e.g. in CI.
# smoke one table per suite, iterations of 100 ms: checks that the suites run, measures nothing.
#
# SUITES=features,graph runs only the suites it names, separated by commas; by default every suite runs:
#   footprint scale columns policies nomatch graph features tails throughput build first-decision modes
#
# modes times Praecepta in its three modes (runtime loading, generated classes, native image) with a plain
# main harness (ModesHarness), each measurement in a fresh process: the first decision, steady-state latency, peak
# memory, and throughput with one decider shared by the throughput suite's thread counts. It builds the native image (the
# modes-native Maven profile) when it finds GraalVM: GRAALVM_HOME, or native-image on the PATH. Without
# GraalVM it skips the native mode and says so.
#
# ORACLE_GRAALVM_HOME adds native images built by Oracle GraalVM, next to that one (#237), one per entry of
# ORACLE_VARIANTS, separated by commas (default: all four; on macOS, which has no G1 in native images, default and pgo):
#   default  Oracle GraalVM's defaults: Serial GC, profiles inferred by its machine-learning model  (mode oracle)
#   pgo      profile-guided optimisation: an instrumented build (--pgo-instrument), a training run of the harness on
#            each model (the measured workload, so the profile suits it better than production traffic would), then
#            the build with --pgo                                                                    (mode oracle-pgo)
#   g1       the G1 collector (--gc=G1; Linux on x64 and AArch64 only)                                (mode oracle-g1)
#   pgo-g1   both                                                                                 (mode oracle-pgo-g1)
# Oracle GraalVM is under the GraalVM Free Terms and Conditions, not open source: the published headline figures
# stay on GraalVM Community, and a run with these variants is a labelled comparison. Run both GraalVMs for the same
# JDK, on the same machine: environment.txt records each image's GraalVM, options and SHA-256.
#
# Build first: mvn -pl praecepta-benchmarks -am package -DskipTests
# The java on the PATH (or $JAVA) runs the benchmarks; its version is recorded.
set -euo pipefail

profile=${1:-full}
root=$(cd "$(dirname "$0")/.." && pwd)
jar=$root/praecepta-benchmarks/target/benchmarks.jar
modes_jar=$root/praecepta-benchmarks/target/modes.jar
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
    modes_runs=(--warmup-seconds 10 --decisions 10000000)
    modes_throughput=(--warmup-seconds 10 --seconds 10)
    pgo_training=(--warmup-seconds 0 --decisions 1000000)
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
    modes_runs=(--warmup-seconds 3 --decisions 2000000)
    modes_throughput=(--warmup-seconds 3 --seconds 3)
    pgo_training=(--warmup-seconds 0 --decisions 1000000)
    ;;
  smoke)
    runs=(-f 1 -wi 1 -w 100ms -i 1 -r 100ms)
    scale=real
    columns=
    policies=unique-1000
    nomatch=mixed-100
    tails=real
    throughput=real
    threads=(1)
    lifecycle=real
    first_forks=1
    features=bkm
    modes_runs=(--warmup-seconds 0.2 --decisions 20000)
    modes_throughput=(--warmup-seconds 0.2 --seconds 0.2)
    pgo_training=(--warmup-seconds 0 --decisions 20000)
    ;;
  *)
    echo "Unknown profile '$profile': use full, quick or smoke" >&2
    exit 1
    ;;
esac
engines=praecepta,camunda,drools
all_suites=footprint,scale,columns,policies,nomatch,graph,features,tails,throughput,build,first-decision,modes
suites=${SUITES:-$all_suites}
for suite in ${suites//,/ }; do
  [[ ",$all_suites," == *",$suite,"* ]] || { echo "Unknown suite '$suite': use some of $all_suites" >&2; exit 1; }
done
mkdir -p "$out"
: > "$out/commands.txt"

# whether the run includes a suite
wanted() {
  [[ ",$suites," == *",$1,"* ]]
}

# appends a command line to commands.txt, exactly as run, with the repository root left out
record() {
  { printf '%q ' "$@"; echo; } | sed "s:$root/::g" >> "$out/commands.txt"
}

sha256() {
  { sha256sum "$1" 2>/dev/null || shasum -a 256 "$1"; } | cut -d ' ' -f 1
}

# The modes suite's native images, each a mode of modes.txt: native_labels[i] built by native_graalvms[i] with
# native_options[i] into native_images[i]. Built first, as the builds replace the jars whose SHA-256 environment.txt
# records (with the same bytes: the build is reproducible).
native_labels=()
native_images=()
native_graalvms=()
native_options=()
oracle=
oracle_variants=()
fixtures_dir=$out/modes-fixtures

# Builds a native image of modes.jar with the modes-native Maven profile, passing the options in NATIVE_IMAGE_OPTIONS,
# into target/<name>; native_build <name> <graalvm> <options> [what else the image depends on, such as profiles]. It
# skips the build when the image's stamp (<name>.built: modes.jar's SHA-256, the GraalVM, the options and the rest)
# is unchanged.
native_build() {
  local name=$1 home=$2 options=$3 depends=${4:-}
  local image=$root/praecepta-benchmarks/target/$name stamp
  stamp=$(printf 'modes.jar %s\n%s\noptions %s\n%s' "$(sha256 "$modes_jar")" "$("$home/bin/native-image" --version 2>&1)" \
    "$options" "$depends")
  if [ -x "$image" ] && [ "$(cat "$image.built" 2>/dev/null)" = "$stamp" ]; then
    echo "== modes: $name is up to date"
    return
  fi
  echo "== modes: building $name with $home${options:+ ($options)}"
  local variables=("GRAALVM_HOME=$home")
  [ -z "$options" ] || variables+=("NATIVE_IMAGE_OPTIONS=$options")
  local build=(env -u NATIVE_IMAGE_OPTIONS "${variables[@]}" "$root/mvnw" -B -f "$root/pom.xml" -pl praecepta-benchmarks -am
    package -DskipTests -Pmodes-native "-Dmodes.native.image=$name")
  record "${build[@]}"
  rm -f "$image.built"
  { echo "== $name"; "${build[@]}"; } >> "$out/modes-native.log" 2>&1 \
    || { echo "The native build of $name failed: see $out/modes-native.log" >&2; exit 1; }
  printf '%s\n' "$stamp" > "$image.built"
}

# Adds a native image to the modes: native_mode <label> <graalvm> <options> [depends]
native_mode() {
  local name=praecepta-modes
  [ "$1" = native ] || name=$name-$1
  native_build "$name" "$2" "$3" "${4:-}"
  native_labels+=("$1")
  native_images+=("$root/praecepta-benchmarks/target/$name")
  native_graalvms+=("$2")
  native_options+=("$3")
}

# Profile-guided optimisation: an instrumented image, a training run of the harness on each model, whose profiles
# (target/pgo/<label>/<model>.iprof) the optimised image is built with; native_pgo <label> <graalvm> <other options>
native_pgo() {
  local label=$1 home=$2 options=$3
  native_build "praecepta-modes-$label-instrumented" "$home" "--pgo-instrument${options:+ $options}"
  local instrumented=$root/praecepta-benchmarks/target/praecepta-modes-$label-instrumented
  local profiles=$root/praecepta-benchmarks/target/pgo/$label
  rm -rf "$profiles"
  mkdir -p "$profiles"
  local model files=() depends=
  for model in real mixed-1000 credit; do
    local train=("$instrumented" "-XX:ProfilesDumpFile=$profiles/$model.iprof" native "$model" "$fixtures_dir" "${pgo_training[@]}")
    echo "== modes: training $label on $model"
    record "${train[@]}"
    { echo "== $label: $model"; "${train[@]}"; } >> "$out/modes-pgo.log" 2>&1 \
      || { echo "The training run of $label on $model failed: see $out/modes-pgo.log" >&2; exit 1; }
    [ -s "$profiles/$model.iprof" ] || { echo "The training run of $label on $model wrote no profile: see $out/modes-pgo.log" >&2; exit 1; }
    files+=("$profiles/$model.iprof")
    depends+="$model.iprof $(sha256 "$profiles/$model.iprof")"$'\n'
  done
  native_mode "$label" "$home" "--pgo=$(IFS=,; echo "${files[*]}")${options:+ $options}" "$depends"
}

if wanted modes; then
  [ -f "$modes_jar" ] || { echo "No $modes_jar: build it first (see the header of this script)" >&2; exit 1; }
  # the models' DMN, inputs and answers, which the PGO training runs read too
  fixtures=("$java" -cp "$jar" io.github.brunopacheco1.praecepta.benchmarks.ModeFixtures "$fixtures_dir")
  record "${fixtures[@]}"
  "${fixtures[@]}" > "$out/modes.log" 2>&1 || { echo "modes fixtures failed: see $out/modes.log" >&2; exit 1; }
  : > "$out/modes-native.log"

  graalvm=${GRAALVM_HOME:-}
  if [ -z "$graalvm" ] && command -v native-image > /dev/null; then
    graalvm=$(python3 -c 'import os, sys; print(os.path.dirname(os.path.dirname(os.path.realpath(sys.argv[1]))))' "$(command -v native-image)")
  fi
  if [ -n "$graalvm" ] && [ -x "$graalvm/bin/native-image" ]; then
    native_mode native "$graalvm" ""
  else
    echo "== modes: no GraalVM (no GRAALVM_HOME, no native-image on the PATH), so the native mode is skipped"
  fi

  if [ -n "${ORACLE_GRAALVM_HOME:-}" ]; then
    oracle=$ORACLE_GRAALVM_HOME
    [ -x "$oracle/bin/native-image" ] || { echo "ORACLE_GRAALVM_HOME has no bin/native-image: $oracle" >&2; exit 1; }
    "$oracle/bin/native-image" --version 2>&1 | grep -q 'Oracle GraalVM' \
      || { echo "ORACLE_GRAALVM_HOME is not Oracle GraalVM: $("$oracle/bin/native-image" --version 2>&1 | sed -n 2p)" >&2; exit 1; }
    # the variants are compared with the native mode: GraalVM Community, for the same JDK
    if [ -n "$graalvm" ]; then
      ! "$graalvm/bin/native-image" --version 2>&1 | grep -q 'Oracle GraalVM' \
        || echo "== modes: warning: the native mode is Oracle GraalVM too ($graalvm), not GraalVM Community" >&2
      jdk() { "$1/bin/native-image" --version 2>&1 | head -n 1 | sed -E 's/^native-image ([0-9]+).*/\1/'; }
      [ "$(jdk "$graalvm")" = "$(jdk "$oracle")" ] \
        || echo "== modes: warning: GraalVM Community is for JDK $(jdk "$graalvm"), Oracle GraalVM for JDK $(jdk "$oracle")" >&2
    fi
    # G1 in native images: Linux on x64 and AArch64 only
    g1=false
    [ "$(uname)" != Linux ] || case "$(uname -m)" in x86_64|amd64|aarch64|arm64) g1=true ;; esac
    if [ -n "${ORACLE_VARIANTS:-}" ]; then
      IFS=, read -r -a oracle_variants <<< "$ORACLE_VARIANTS"
    elif $g1; then
      oracle_variants=(default pgo g1 pgo-g1)
    else
      oracle_variants=(default pgo)
      echo "== modes: no G1 in native images on $(uname) $(uname -m), so the g1 and pgo-g1 variants are skipped"
    fi
    for variant in "${oracle_variants[@]}"; do
      case "$variant" in
        default|pgo) ;;
        g1|pgo-g1) $g1 || { echo "The $variant variant needs G1, which native images have on Linux x64 and AArch64 only" >&2; exit 1; } ;;
        *) echo "Unknown Oracle GraalVM variant '$variant': use some of default,pgo,g1,pgo-g1" >&2; exit 1 ;;
      esac
    done
    for variant in "${oracle_variants[@]}"; do
      case "$variant" in
        default) native_mode oracle "$oracle" "" ;;
        pgo) native_pgo oracle-pgo "$oracle" "" ;;
        g1) native_mode oracle-g1 "$oracle" "--gc=G1" ;;
        pgo-g1) native_pgo oracle-pgo-g1 "$oracle" "--gc=G1" ;;
      esac
    done
  fi
fi

jmh() {
  local suite=$1
  shift
  local command=("$java" -jar "$jar" -foe true -rf json -rff "$out/$suite.json" "$@")
  echo "== $suite: $*"
  record "${command[@]}"
  "${command[@]}" > "$out/$suite.log" 2>&1 || { echo "$suite failed: see $out/$suite.log" >&2; exit 1; }
}

# One run of the modes harness in a fresh process, as one row of modes.txt: modes_run <run> <size> <mode> <command...>,
# where the mode names the row (a native image's label: the harness itself says native); the throughput runs fill
# threads and ops_ms, the others leave them "-".
# The process start is the time python3 notes just before it replaces itself with the command (exec), so the time to
# the first answer counts the whole process. Runs other than "first" measure the peak memory with /usr/bin/time on
# macOS; on Linux the harness reads it from /proc.
modes_run() {
  local run=$1 size=$2 mode=$3
  shift 3
  local command=("$@")
  if [ "$run" != first ] && [ "$(uname)" = Darwin ]; then
    command=(/usr/bin/time -l "${command[@]}")
  fi
  local status=0
  python3 -c 'import os, sys, time
start = time.time_ns() // 1000
with open(sys.argv[1], "w") as stamp:
    stamp.write(str(start))
os.execvp(sys.argv[2], sys.argv[2:])' "$out/modes.stamp" "${command[@]}" > "$out/modes.out" 2> "$out/modes.err" || status=$?
  { echo "== $run: $*"; cat "$out/modes.out" "$out/modes.err"; } >> "$out/modes.log"
  local line
  line=$(grep '^result ' "$out/modes.out" || true)
  if [ "$status" -ne 0 ] || [ -z "$line" ]; then
    echo "modes: $* failed (exit $status): see $out/modes.log" >&2
    exit 1
  fi
  field() {
    local value
    value=$(sed -n "s/.* $1=\([^ ]*\).*/\1/p" <<< "$line")
    echo "${value:--}"
  }
  local start rss
  start=$(cat "$out/modes.stamp")
  rss=$(field rss_kb)
  if [ "$(uname)" = Darwin ]; then
    rss=$(LC_ALL=C awk '/maximum resident set size/ { printf "%d", $1 / 1024 }' "$out/modes.err")
  fi
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$mode" "$(field model)" "$run" \
    "$(LC_ALL=C awk -v a="$(field answer_us)" -v s="$start" 'BEGIN { printf "%.1f", (a - s) / 1000 }')" \
    "$(LC_ALL=C awk -v m="$(field main_us)" -v s="$start" 'BEGIN { printf "%.1f", (m - s) / 1000 }')" \
    "${rss:--}" "$(field decisions)" "$(field mean_ns)" "$(field p50_ns)" "$(field p90_ns)" "$(field p99_ns)" "$(field p999_ns)" \
    "$(field max_ns)" "$(field timer_ns)" "$size" "$(field threads)" "$(field ops_ms)" >> "$out/modes.txt"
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
  if wanted modes; then
    echo "modes.jar sha256: $(sha256 "$modes_jar")"
    [ "${native_labels[0]:-}" = native ] || echo "graalvm: not found, native mode skipped"
    for ((i = 0; i < ${#native_labels[@]}; i++)); do
      label=${native_labels[i]} home=${native_graalvms[i]}
      prefix=$label
      [ "$label" != native ] || prefix=
      echo "${prefix:+$prefix }graalvm: $("$home/bin/native-image" --version 2>&1 | sed -n 2p)"
      echo "${prefix:+$prefix }native-image: $("$home/bin/native-image" --version 2>&1 | head -n 1)"
      [ "$label" = native ] || echo "$label options: $(sed "s:$root/::g" <<< "${native_options[i]:-none, the defaults}")"
      echo "$(basename "${native_images[i]}") sha256: $(sha256 "${native_images[i]}")"
    done
    [ -z "$oracle" ] || [[ " ${oracle_variants[*]} " != *pgo* ]] || echo "pgo training: ${pgo_training[*]}, on each model"
  fi
} > "$out/environment.txt"
cat "$out/environment.txt"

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

# Praecepta in each mode, each measurement in a fresh process (ModesHarness), then the JVM modes under JMH (latency and
# throughput), for comparison, and the input paths of the generated classes
if wanted modes; then
  echo "== modes"
  modes=(runtime generated ${native_labels[@]+"${native_labels[@]}"})
  printf 'mode\tmodel\trun\tfirst_ms\tmain_ms\trss_kb\tdecisions\tmean_ns\tp50_ns\tp90_ns\tp99_ns\tp999_ns\tmax_ns\ttimer_ns\tsize_bytes\tthreads\tops_ms\n' \
    > "$out/modes.txt"
  for model in real mixed-1000 credit; do
    for ((m = 0; m < ${#modes[@]}; m++)); do
      mode=${modes[m]}
      if [ "$m" -ge 2 ]; then
        image=${native_images[m - 2]}
        command=("$image" native "$model" "$fixtures_dir")
        size=$(wc -c < "$image" | tr -d ' ')
      else
        command=("$java" -jar "$modes_jar" "$mode" "$model" "$fixtures_dir")
        size=$(wc -c < "$modes_jar" | tr -d ' ')
      fi
      record "${command[@]}" --first
      for _ in $(seq "$first_forks"); do
        modes_run first "$size" "$mode" "${command[@]}" --first
      done
      # macOS has no /proc: /usr/bin/time measures the peak memory there, in a run of its own
      [ "$(uname)" != Darwin ] || modes_run first-rss "$size" "$mode" "${command[@]}" --first
      record "${command[@]}" "${modes_runs[@]}"
      modes_run steady "$size" "$mode" "${command[@]}" "${modes_runs[@]}"
      for t in "${threads[@]}"; do
        record "${command[@]}" --threads "$t" "${modes_throughput[@]}"
        modes_run throughput "$size" "$mode" "${command[@]}" --threads "$t" "${modes_throughput[@]}"
      done
    done
  done
  rm -rf "$fixtures_dir" "$out/modes.stamp" "$out/modes.out" "$out/modes.err"
  jmh modes-jmh ModesBenchmark "${runs[@]}" -bm avgt,sample -tu ns
  for t in "${threads[@]}"; do
    jmh "modes-throughput-$t" ModesThroughputBenchmark "${runs[@]}" -t "$t"
  done
  jmh modes-inputs InputPathBenchmark "${runs[@]}" -prof gc
fi

python3 "$root/praecepta-benchmarks/summarise.py" "$out"
echo "Results: $out"
