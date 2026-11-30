#!/usr/bin/env bash
set -euo pipefail
# Independent local service: Ctrl+C simulates a failure.
exec python3 -m http.server 9090 --bind 127.0.0.1
