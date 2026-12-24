#!/usr/bin/env bash
# Checks shared by CI and local runs: each CI job runs one segment; locally run everything with no arguments.
#   tools/check.sh            # everything
#   tools/check.sh core cli   # only these segments: core | cli | app | relay
# Requires: core and app need JDK 17; app also needs the Android SDK and Go (the APK embeds programs built
# from companions/tailscale); cli needs Python 3.10+; relay needs Go.
set -euo pipefail
cd "$(dirname "$0")/.."
PY="${PYTHON:-python3}"

core() {
  ./gradlew :core:test --stacktrace
}

cli() {
  # cliTest runs cliContractTest first (invokes the Python CLI through a real subprocess), then the unittests under companions/vexia_zovex/tests.
  ./gradlew :core:cliTest -Pvexia_zovexPython="$PY" --stacktrace
  "$PY" -m unittest discover -s tools/i18n -v
  "$PY" tools/i18n/translations.py check
  "$PY" -m unittest discover -s tools -p 'test_pull_logs.py' -v
  "$PY" -m unittest discover -s tools/voice-models -v
  "$PY" -m unittest discover -s plugins -p 'test_*.py' -v
  "$PY" -m unittest discover -s tools/mcp/tests -p 'test_*.py' -v
  "$PY" tools/mcp/build_catalog.py --check
  "$PY" -m unittest discover -s tools/sandbox -p 'test_*.py' -v
  "$PY" -m unittest discover -s tools/release -p 'test_*.py' -v
}

app() {
  (cd companions/tailscale && go vet ./... && go test ./...)
  # assembleDebug verifies packaging paths that unit tests cannot reach; device tests are compiled but not run.
  ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin --stacktrace
  # Existing issues are frozen in app/lint-baseline.xml; only new error-level issues are blocked.
  ./gradlew :app:lintDebug --stacktrace
}

relay() {
  (cd companions/relay && go test ./...)
  # relayTest go-builds the real gateway first, then runs the Kotlin-to-gateway-to-tunnel path end to end over loopback.
  ./gradlew :core:relayTest --stacktrace
}

steps=("$@")
[ ${#steps[@]} -eq 0 ] && steps=(core cli app relay)
for s in "${steps[@]}"; do
  case "$s" in
    core|cli|app|relay) echo "== $s"; "$s" ;;
    *) echo "unknown check segment: $s (choose from core, cli, app, relay)" >&2; exit 2 ;;
  esac
done
