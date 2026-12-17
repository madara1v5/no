#!/usr/bin/env bash
# Compiles the whole app into a private temp dir and prints javac errors (safe to run concurrently).
cd "$(dirname "$0")/.."
SDK=${SDK:-/tmp/claude-0/s/067287888229/scratchpad/sdk}
W=$(mktemp -d /tmp/claude-0/s/067287888229/scratchpad/cc.XXXX)
find app/src/main/java -name '*.java' > "$W/s.txt"
if javac -nowarn -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$SDK/platform/android.jar" -d "$W/c" @"$W/s.txt" 2>"$W/err"; then
  echo "COMPILE OK"
else
  grep -v -E 'Picked up|^Note:' "$W/err"; echo "COMPILE FAILED"
fi
rm -rf "$W"
