#!/bin/sh
# Builds the app, emptiness.apk, with the newest Emptiness, on any computer with Docker, Java 17 and the Android SDK.
# With another one: ./build.sh ../Emptiness its-branch
# Debian and proot are used again when they are there. parts.sh gets newer ones.
set -eu

here=$(dirname "$0")
"$here/agent.sh" "$@"
cd "$here"
[ -f parts/lib/arm64-v8a/libproot.so ] || ./parts.sh
./gradlew --quiet assembleRelease
cp app/build/outputs/apk/release/app-release.apk emptiness.apk
ls -l emptiness.apk
