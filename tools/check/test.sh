#!/bin/bash
# Unit tests without Gradle: the pure packages (sim, world, room) and their tests, run with the
# tiny JUnit stand-in in tools/check/junit. Run from anywhere; ReplayTest reads
# src/test/resources/traces relative to the repo root, so this cds there.
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
T=$(mktemp -d)
cd "$ROOT"
javac -nowarn -d "$T/main" $(find src/main/java/dev/concord/sim src/main/java/dev/concord/world src/main/java/dev/concord/room -name '*.java') || exit 1
javac -nowarn -d "$T/test" -cp "$T/main" $(find tools/check/junit -name '*.java') $(find src/test/java -name '*.java') || exit 1
cls=$(cd src/test/java && find . -name '*Test.java' | sed 's|^\./||;s|\.java$||;s|/|.|g')
java -cp "$T/main:$T/test" Run $cls 2>&1 | grep -v 'Picked up'
status=${PIPESTATUS[0]}
rm -rf "$T"
exit "$status"
