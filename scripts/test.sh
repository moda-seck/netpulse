#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
bash scripts/build.sh
mkdir -p build/test-classes
find src/test/java -name '*.java' > build/test-sources.txt
javac --release 21 --add-modules jdk.httpserver -encoding UTF-8 -cp build/classes -d build/test-classes @build/test-sources.txt
java --add-modules jdk.httpserver -cp build/classes:build/test-classes netpulse.NetPulseTest

bash scripts/dependencies.sh
java --add-modules jdk.httpserver -cp "build/classes:build/test-classes:build/lib/*" netpulse.SqliteHistoryTest
