#!/bin/sh
cd "$(dirname "$0")" && mkdir -p dist  # needs Java 25
./gradlew -q build && cp build/libs/claudecraft-0.1.1+26.3.jar dist/
# 26.4 is disabled: the bundled UnionClef code only compiles for 26.3 so far
ls dist
