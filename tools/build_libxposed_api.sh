#!/bin/sh
# Builds app/libs/libxposed-api-102.jar, the compile-only libxposed API (modern Xposed API 102) that
# SystemHook compiles against. It is NOT packaged into the APK: LSPosed provides these classes at runtime.
# Sources come from the stacked-recents project (Apache-2.0, see app/libs/libxposed-api-LICENSE):
#   $SRC/libxposed-api/**/*.java   the API
#   $SRC/stubs/io/github/libxposed/annotation/*.java   annotation stubs (packaged)
#   $SRC/stubs/androidx/annotation/*.java   androidx annotation stubs (compiled against, left OUT of the jar)
# Usage: tools/build_libxposed_api.sh [SRC_APP_DIR]
set -eu
SRC=${1:-/root/phone/stacked-recents/app}
ANDROID_JAR=${ANDROID_JAR:-/opt/android-sdk/android-36/android.jar}
HERE=$(cd "$(dirname "$0")/.." && pwd)
OUT=$HERE/app/libs/libxposed-api-102.jar
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
find "$SRC/libxposed-api" "$SRC/stubs" -name '*.java' > "$WORK/sources.txt"
mkdir "$WORK/classes"
javac --release 17 -nowarn -cp "$ANDROID_JAR" -d "$WORK/classes" @"$WORK/sources.txt"
rm -rf "$WORK/classes/androidx"
mkdir -p "$HERE/app/libs"
jar cf "$OUT" -C "$WORK/classes" .
echo "wrote $OUT"
