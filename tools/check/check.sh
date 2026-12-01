#!/bin/bash
# Compile check without Gradle, for Claude's cloud sessions (the owner builds with Gradle).
# Usage: tools/check/check.sh <neoforge jar>   (build/moddev/artifacts/neoforge-21.1.268.jar)
# Compiles src/main against the jar plus the stubs in tools/check/stubs, running javac through
# flow analysis (effectively final, definite assignment) even past errors. Errors in the files
# that need GLFW or JEI (library gaps in the stubs) are expected: 37 of them. Anything else is
# printed and is real. The jar carries sources too: javac fills gaps from them and reports errors
# inside them, which are noise and not counted (only errors in src/main count).
set -u
J=${1:?usage: check.sh NEOFORGE_JAR}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
T=$(mktemp -d)
javac -nowarn -proc:none -d "$T/stubs" $(find "$ROOT/tools/check/stubs" -name '*.java') 2>&1 | grep -v 'Picked up'
javac -nowarn -proc:none -Xmaxerrs 100000 -XDshould-stop.ifError=FLOW -d "$T/main" -cp "$J:$T/stubs" \
    $(find "$ROOT/src/main/java" -name '*.java') 2>&1 | grep -v 'Picked up' > "$T/log"
EXPECTED='dev/concord/(Concord|client/ConcordClient|client/ui/KitScreen|client/ui/ShellScreen|compat/jei/[A-Za-z]+)\.java:'
awk -v root="$ROOT/src/main/java/" '/: error:/{keep = (index($0, root) == 1)} keep' "$T/log" > "$T/ours"
total=$(grep -c ': error:' "$T/ours")
real=$(grep ': error:' "$T/ours" | grep -v -E "$EXPECTED" | wc -l)
echo "errors: $total ($real outside the expected library gaps)"
awk -v re="$EXPECTED" '/: error:/{show = ($0 !~ re)} show' "$T/ours" | sed "s|$ROOT/src/main/java/||" | head -80
rm -rf "$T"
[ "$real" -eq 0 ]
