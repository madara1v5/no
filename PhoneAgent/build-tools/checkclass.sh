#!/usr/bin/env bash
# Compile ONE source file against the original app classes and fingerprint-diff it.
#   checkclass.sh app/src/main/java/com/phoneagent/app/core/Agent.java [-v]
# Output: javac errors, or the dexdiff report for that class and its inner classes.
set -uo pipefail
S=/tmp/claude-0/s/067287888229/scratchpad
SDK=$S/sdk
F=$(readlink -f "$1"); shift
REL=${F#*/java/}; CLS=${REL%.java}
W=$(mktemp -d "$S/check.XXXX")
mkdir -p "$W/cls" "$W/dex"
javac -nowarn -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$SDK/platform/android.jar" \
  -cp "$S/orig-classes.jar" -d "$W/cls" "$F" 2>&1 | grep -v 'Picked up' | grep -v '^Note:' || true
if [ -z "$(find "$W/cls" -name '*.class')" ]; then echo "COMPILE FAILED"; exit 1; fi
find "$W/cls" -name '*.class' > "$W/c.txt"
"$SDK/build-tools/d8" --debug --min-api 26 --lib "$SDK/platform/android.jar" --classpath "$S/orig-classes.jar" \
  --output "$W/dex" @"$W/c.txt" 2>&1 | grep -v 'Picked up' | head -20
python3 "$(dirname "$0")/dexdiff.py" "$S/apk/classes.dex" "$W/dex/classes.dex" --pkg "L$CLS" "$@"
rm -rf "$W"
