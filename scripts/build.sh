#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/classes
find src/main/java -name '*.java' > build/sources.txt
javac --release 21 --add-modules jdk.httpserver -encoding UTF-8 -d build/classes @build/sources.txt
cp -R src/main/resources/. build/classes/
jar --create --file build/netpulse.jar --main-class netpulse.Main -C build/classes .
echo 'Built build/netpulse.jar'
