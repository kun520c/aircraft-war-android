#!/usr/bin/env bash
set -euo pipefail

mode=${1:-all}
if [[ $# -gt 1 || ( "$mode" != all && "$mode" != legacy && "$mode" != geometry ) ]]; then
    printf 'Usage: JUNIT_JAR=/absolute/path/to/junit-platform-console-standalone-1.11.4.jar %s [all|legacy|geometry]\n' "$0" >&2
    exit 2
fi

if [[ ${JUNIT_JAR:-} != /* || ! -f "$JUNIT_JAR" || ! -r "$JUNIT_JAR" ]]; then
    printf 'Set JUNIT_JAR to the absolute path of a readable JUnit Console 1.11.4 JAR.\n' >&2
    exit 2
fi

tool_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
repo_dir=$(cd -- "$tool_dir/../.." && pwd -P)
legacy_dir="$repo_dir/legacy-desktop"
fixtures_dir="$repo_dir/docs/core-migration"
run_dir=$(mktemp -d "${TMPDIR:-/tmp}/aircraft-war-baseline.XXXXXX")
printf 'Baseline run directory: %s\n' "$run_dir"
cd -- "$run_dir"
mkdir -p classes src tmp

junit_version=$(java -jar "$JUNIT_JAR" --version)
if [[ ${junit_version%%$'\n'*} != 'JUnit Platform Console Launcher 1.11.4' ]]; then
    printf 'JUnit Console 1.11.4 required. Found: %s\n' "$junit_version" >&2
    exit 2
fi

find "$legacy_dir/src/edu" -name '*.java' -print0 |
    xargs -0 javac --release 11 -encoding UTF-8 -d classes
cp -R "$legacy_dir/src/images" "$legacy_dir/src/videos" src/

run_junit() {
    local suite=$1
    shift
    printf '\nRunning %s tests. XML reports: %s/reports/%s\n' "$suite" "$run_dir" "$suite"
    java -Djava.awt.headless=true -Djava.io.tmpdir="$run_dir/tmp" -jar "$JUNIT_JAR" execute \
        --class-path "classes:$suite-tests" --reports-dir "reports/$suite" \
        --fail-if-no-tests --disable-ansi-colors "$@"
}

status=0
if [[ "$mode" != geometry ]]; then
    mkdir legacy-tests
    find "$legacy_dir/test" -name '*.java' -print0 |
        xargs -0 javac --release 11 -encoding UTF-8 -cp "$JUNIT_JAR:classes" -d legacy-tests
    run_junit legacy --scan-class-path legacy-tests || status=$?
fi

if [[ "$mode" != legacy ]]; then
    mkdir geometry-tests fixtures
    cp "$fixtures_dir/M00A_SPRITES.csv" "$fixtures_dir/M00A_COLLISIONS.csv" fixtures/
    find "$tool_dir/src" -name '*.java' -print0 |
        xargs -0 javac --release 11 -encoding UTF-8 -cp "$JUNIT_JAR:classes" -d geometry-tests
    run_junit geometry --select-class edu.hitsz.migration.LegacyGeometryTest || status=$?
fi

exit "$status"
