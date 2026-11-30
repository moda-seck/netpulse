#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ! -f build/netpulse.jar ]]; then bash scripts/build.sh; fi
exec java --add-modules jdk.httpserver -jar build/netpulse.jar "$@"
