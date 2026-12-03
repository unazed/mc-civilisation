#!/bin/bash
# Compile check without Gradle, for Claude's cloud sessions (the owner builds with Gradle).
# Usage: tools/check/check.sh <neoforge jar>   (build/moddev/artifacts/neoforge-21.1.268.jar)
# Compiles src/main against the jar plus the stubs in tools/check/stubs, running javac through
# flow analysis (effectively final, definite assignment) even past errors. Errors that are gaps in
# the stubs (FML, GLFW, JEI: see below) are expected. Anything else is printed and is real. The jar carries sources too: javac fills gaps from them and reports errors
# inside them, which are noise and not counted (only errors in src/main count).
set -u
J=${1:?usage: check.sh NEOFORGE_JAR}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
T=$(mktemp -d)
javac -nowarn -proc:none -d "$T/stubs" $(find "$ROOT/tools/check/stubs" -name '*.java') 2>&1 | grep -v 'Picked up'
javac -nowarn -proc:none -Xmaxerrs 100000 -XDshould-stop.ifError=FLOW -d "$T/main" -cp "$J:$T/stubs" \
    $(find "$ROOT/src/main/java" -name '*.java') 2>&1 | grep -v 'Picked up' > "$T/log"
# An error is a library gap if it's in the JEI plugin, or in one of the files that need FML's
# annotations, GLFW or the mod container and its message names one of those. Anything else is real,
# even in those files (a stale field once hid there).
awk -v root="$ROOT/src/main/java/" '/: error:/{keep = (index($0, root) == 1)} keep' "$T/log" | sed "s|$ROOT/src/main/java/||" > "$T/ours"
awk '
function flush() {
    if (block == "") return
    total++
    gap = block ~ /^dev\/concord\/compat\/jei\// \
        || block ~ /^dev\/concord\/(Concord|client\/ConcordClient|client\/ui\/KitScreen|client\/ui\/ShellScreen)\.java:/ \
           && block ~ /(fml|distmarker|lwjgl|GLFW|ModContainer|ModConfig|class Mod[^a-zA-Z]|class Mod$|variable Dist|Mod\.EventBusSubscriber)/
    if (!gap) { real++; printf "%s", block }
    block = ""
}
/: error:/ { flush() }
{ block = block $0 "\n" }
END { flush(); print "errors: " total+0 " (" real+0 " outside the expected library gaps)" > "/dev/stderr"; exit real > 0 }
' "$T/ours" 2> "$T/count" | head -80
status=${PIPESTATUS[0]}
cat "$T/count"
rm -rf "$T"
exit "$status"
