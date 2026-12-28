#!/bin/sh
cd "$(dirname "$0")" && mkdir -p dist  # needs Java 25
./gradlew -q clean build && cp build/libs/claudecraft-0.1.2+26.3.jar dist/ &&
./gradlew -q clean build -Pminecraft_version=26.4.1 -Pfabric_api_version=0.170.0+26.4.1 -Pmodmenu_version=22.0.0-rc.3 && cp build/libs/claudecraft-0.1.2+26.4.1.jar dist/
