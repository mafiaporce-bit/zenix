#!/usr/bin/env bash
# Run from a private checkout; this script never installs or publishes anything.
set -euo pipefail
cd "$(dirname "$0")/.."
node --test tests/*.test.mjs
if [[ -f app/zenix-debug.keystore ]]; then
  python3 tests/check-source.py
else
  echo 'Source-only export: skipping only the pre-existing signing-file presence check.'
  python3 tests/check-source.py $(python3 - <<'PYTHON'
import re
from pathlib import Path
for name in re.findall(r'^    def (test_\w+)\(self\):', Path('tests/check-source.py').read_text(), re.M):
    if name != 'test_same_signing_key':
        print('SourceChecks.' + name)
PYTHON
)
fi
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
sources=()
for f in app/src/main/java/com/jpsums/zenix/*.java tests/*.java; do
  [[ ! -f "$f" ]] || sources+=("$f")
done
if (( ${#sources[@]} )); then
  if command -v javac >/dev/null; then
    javac -d "$tmp" "${sources[@]}"
  else
    java -m jdk.compiler/com.sun.tools.javac.Main -d "$tmp" "${sources[@]}"
  fi
  for f in tests/*Test.java; do
    [[ ! -f "$f" ]] || java -cp "$tmp" "com.jpsums.zenix.$(basename "$f" .java)"
  done
fi
if [[ "${1:-}" == "--build" ]]; then
  if [[ ! -f app/zenix-debug.keystore ]]; then
    echo 'The original app/zenix-debug.keystore is missing. Do not generate a replacement.' >&2
    exit 1
  fi
  if [[ -x ./gradlew ]]; then
    ./gradlew :app:assembleDebug --no-daemon
  else
    gradle :app:assembleDebug --no-daemon
  fi
  echo 'APK built locally. Nothing installed or published.'
fi
