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
  # cliTest 先跑 cliContractTest（经真实子进程调 Python CLI），再跑 companions/vexia_zovex/tests 下的 unittest。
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
  # assembleDebug 验证单测碰不到的打包路径；设备测试只编译、不运行。
  ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin --stacktrace
  # 存量问题冻结在 app/lint-baseline.xml，只拦新增的错误级问题。
  ./gradlew :app:lintDebug --stacktrace
}

relay() {
  (cd companions/relay && go test ./...)
  # relayTest 先 go build 出真实网关，再在回环上跑 Kotlin→网关→隧道全链路。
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
