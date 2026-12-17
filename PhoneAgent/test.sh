#!/usr/bin/env bash
# Runs the JVM unit tests for the platform-independent core package (com.phoneagent.app.core).
# The core package only needs java.* and org.json, so it runs on a plain JVM with the
# Android-compatible org.json (build-tools/android-json.jar).
#   ./test.sh            -> all tests in app/src/test/java
set -euo pipefail
cd "$(dirname "$0")"
OUT=out/test
rm -rf "$OUT" && mkdir -p "$OUT"
CP="build-tools/android-json.jar:build-tools/junit.jar:build-tools/hamcrest.jar"
find app/src/main/java/com/phoneagent/app/core app/src/test/java -name '*.java' > "$OUT/sources.txt"
javac -nowarn -encoding UTF-8 -source 11 -target 11 -Xlint:-options -cp "$CP" -d "$OUT" @"$OUT/sources.txt" 2>&1 | grep -v 'Picked up' || true
TESTS=$(cd app/src/test/java && find . -name '*Test.java' | sed 's|^\./||; s|\.java$||; s|/|.|g' | sort)
[ -z "$TESTS" ] && { echo "no tests"; exit 0; }
java -cp "$OUT:$CP" org.junit.runner.JUnitCore $TESTS 2>&1 | grep -v 'Picked up'
