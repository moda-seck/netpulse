#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if ! command -v mvn >/dev/null; then
  echo 'Maven is required for SQLite JDBC (macOS: brew install maven).' >&2
  exit 1
fi
mkdir -p build/lib
mvn -B -q org.apache.maven.plugins:maven-dependency-plugin:3.7.1:copy-dependencies -DincludeScope=runtime -DoutputDirectory="$PWD/build/lib"
