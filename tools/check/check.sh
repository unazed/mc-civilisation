#!/bin/bash
# Compile check and tests without Gradle, for Claude's cloud sessions (the owner builds with Gradle).
# Usage: tools/check/check.sh /path/to/neoforge-21.1.268.jar
# The jar is in build/moddev/artifacts on a machine that has run Gradle. Stubs stand in for the
# libraries that jar doesn't carry (slf4j, joml, GLFW constants, a few FML types). compat/jei is
# skipped: its API needs more libraries than are worth stubbing.
set -u
J=${1:?usage: check.sh NEOFORGE_JAR}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
T=$(mktemp -d)
javac -proc:none -d "$T/stubs" $(find "$ROOT/tools/check/stubs" -name '*.java') 2>&1 | grep -v 'Picked up'
javac --release 21 -proc:none -Xmaxerrs 500 -cp "$J:$T/stubs" -d "$T/main" \
    $(find "$ROOT/src/main/java" -name '*.java' ! -path '*/compat/jei/*') 2>&1 | grep -v 'Picked up' > "$T/main.log"
errors=$(grep -c ': error:' "$T/main.log")
echo "compile errors: $errors"
if [ "$errors" -gt 0 ]; then grep -A3 ': error:' "$T/main.log" | sed "s|$ROOT/src/main/java/||" | head -60; exit 1; fi
javac -proc:none -d "$T/junit" $(find "$ROOT/tools/check/junit" -name '*.java') 2>&1 | grep -v 'Picked up'
CP="$T/test:$T/main:$T/junit:$T/stubs:$J"
javac -proc:none -d "$T/test" -cp "$CP" $(find "$ROOT/src/test/java" -name '*.java') 2>&1 | grep -v 'Picked up'
pass=0; fail=0
for c in $(cd "$ROOT/src/test/java" && find . -name '*Test.java' | sed 's|^\./||;s|\.java$||;s|/|.|g'); do
    out=$(java -cp "$CP" Run "$c" 2>&1 | grep -v 'Picked up')
    echo "$out" | grep FAIL
    line=$(echo "$out" | tail -1)
    pass=$((pass + $(echo "$line" | awk '{print $1}'))); fail=$((fail + $(echo "$line" | awk '{print $3}')))
done
echo "tests: $pass passed, $fail failed"
rm -rf "$T"
[ "$fail" -eq 0 ]
