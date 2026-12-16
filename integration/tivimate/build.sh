#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
ROOT=integration/tivimate
WORK="${TIVIMATE_BUILD_DIR:-$PWD/build/tivimate}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK required}}"
BT="$SDK/build-tools/35.0.0"
UI="${1:?Supply the source-built sideload staging APK}"
mkdir -p "$WORK"/{classes,helper,relocated,tools}
# Public build dependencies only; no machine-specific tool paths or signing keys.
curl -fsSL https://repo.maven.apache.org/maven2/org/smali/dexlib2/2.5.2/dexlib2-2.5.2.jar -o "$WORK/tools/dexlib.jar"
curl -fsSL https://repo.maven.apache.org/maven2/com/google/guava/guava/27.1-android/guava-27.1-android.jar -o "$WORK/tools/guava.jar"
python3 "$ROOT/check-tools.py" "$WORK/tools"
javac -source 8 -target 8 -bootclasspath "$SDK/platforms/android-36/android.jar" \
    -d "$WORK/classes" "$ROOT"/java/*.java
"$BT/d8" --min-api 26 --lib "$SDK/platforms/android-36/android.jar" \
    --output "$WORK/helper" "$WORK"/classes/com/arvio/mergeproof/*.class
java -Xmx2g -cp "$WORK/tools/dexlib.jar:$WORK/tools/guava.jar" \
    "$ROOT/RelocateHost.java" "$ROOT/host/player-v3.apk" "$WORK/relocated"
read -r VERSION NAME < <(python3 - <<'PY'
import re
from pathlib import Path
s=Path("app/build.gradle.kts").read_text()
print(re.search(r'versionCode = (\d+)',s)[1],re.search(r'versionName = "([^"]+)"',s)[1])
PY
)
python3 "$ROOT/package.py" "$UI" "$WORK" "$VERSION" "$NAME"
"$BT/zipalign" -f -P 16 4 "$WORK/combined-unsigned.apk" "$WORK/combined-aligned.apk"
echo "Unsigned combined APK: $WORK/combined-aligned.apk"
