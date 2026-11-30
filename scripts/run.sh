#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
bash scripts/dependencies.sh
bash scripts/build.sh
exec java --add-modules jdk.httpserver -cp "build/netpulse.jar:build/lib/*" netpulse.Main "$@"
