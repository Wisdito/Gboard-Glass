#!/usr/bin/env bash
# Usage: tools/patch-gboard.sh GboardGlass.apk [gboard base.apk split_*.apk ...]
# Without Gboard APKs, the installed ones are pulled over adb. Needs Java 17+ and LSPATCH_JAR.
set -euo pipefail

MODULE="${1:?usage: patch-gboard.sh GboardGlass.apk [gboard apks...]}"
shift
: "${LSPATCH_JAR:?Get the jar from https://github.com/JingMatrix/LSPatch/releases and export LSPATCH_JAR=/path/to/it}"

PKG="${GBOARD_PKG:-com.google.android.inputmethod.latin}"
WORK=build/patch
rm -rf "$WORK"
mkdir -p "$WORK/stock" "$WORK/out"

if [ "$#" -eq 0 ]; then
  for path in $(adb shell pm path "$PKG" | tr -d '\r' | sed 's/^package://'); do
    adb pull "$path" "$WORK/stock/"
  done
  set -- "$WORK"/stock/*.apk
fi

java -jar "$LSPATCH_JAR" -f -l 2 -m "$MODULE" -o "$WORK/out" "$@"
echo "Patched APKs are in $WORK/out. Install with: adb install-multiple $WORK/out/*.apk"
