#!/usr/bin/env bash
set -euo pipefail
ROOT=integration/tivimate/smoke
WORK=build/tivimate/smoke
BT="$ANDROID_HOME/build-tools/35.0.0"
mkdir -p "$WORK"/{classes,dex,results}
javac --release 8 -classpath "$ANDROID_HOME/platforms/android-36/android.jar" -d "$WORK/classes" "$ROOT/PlayerSmoke.java"
"$BT/d8" --min-api 26 --lib "$ANDROID_HOME/platforms/android-36/android.jar" --output "$WORK/dex" "$WORK"/classes/com/arvio/tv/integration/smoke/*.class
"$BT/aapt" package -f -M "$ROOT/AndroidManifest.xml" -I "$ANDROID_HOME/platforms/android-36/android.jar" -F "$WORK/test-unsigned.apk"
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("build/tivimate/smoke/test-unsigned.apk", "a") as z:
    z.write("build/tivimate/smoke/dex/classes.dex", "classes.dex")
PY
"$BT/zipalign" -f 4 "$WORK/test-unsigned.apk" "$WORK/test-aligned.apk"
"$BT/apksigner" sign --ks app/release.keystore --ks-key-alias "$RELEASE_KEY_ALIAS" \
  --ks-pass env:RELEASE_KEYSTORE_PASSWORD --key-pass env:RELEASE_KEY_PASSWORD \
  --out "$WORK/test.apk" "$WORK/test-aligned.apk"
ffmpeg -hide_banner -loglevel error -y -f lavfi -i "testsrc2=size=1280x720:rate=25" \
  -t 30 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -f mpegts "$WORK/demo.ts"
python3 "$ROOT/server.py" &
server=$!
trap 'kill "$server" 2>/dev/null || true' EXIT
adb root
adb wait-for-device
adb shell wm size 1080x1920
adb shell wm density 240
adb reverse tcp:8765 tcp:8765
adb shell settings put secure immersive_mode_confirmations confirmed
adb install build/tivimate/production/ExtremeTV.apk
adb shell monkey -p com.arvio.tv.beta -c android.intent.category.LAUNCHER 1
sleep 5
adb shell am force-stop com.arvio.tv.beta
adb shell 'mkdir -p /data/data/com.arvio.tv.beta/files /data/data/com.arvio.tv.beta/shared_prefs'
adb shell 'echo private-upgrade-preservation > /data/data/com.arvio.tv.beta/files/private-upgrade-sentinel'
adb shell 'stat -c %u /data/data/com.arvio.tv.beta' > "$WORK/results/uid-before.txt"
adb install -r build/tivimate/Extreme-Hub-TiviMate.apk
adb shell 'stat -c %u /data/data/com.arvio.tv.beta' > "$WORK/results/uid-after.txt"
cmp "$WORK/results/uid-before.txt" "$WORK/results/uid-after.txt"
adb shell cat /data/data/com.arvio.tv.beta/files/private-upgrade-sentinel | grep -q private-upgrade-preservation
echo 'PASS: production APK replaced in place; UID and private file retained' > "$WORK/results/upgrade.txt"
adb install "$WORK/test.apk"
# The disposable Google APIs image's launcher can ANR during display resizing
# and steal remote input with a system dialog. It is not used by this test,
# which launches the app directly through instrumentation.
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher
adb shell am force-stop com.google.android.apps.nexuslauncher
adb logcat -c
adb shell am instrument -w com.arvio.tv.integration.smoke/.PlayerSmoke | tee "$WORK/results/instrumentation.txt"
adb logcat -d > "$WORK/results/logcat.txt"
adb pull /data/data/com.arvio.tv.beta/files/smoke "$WORK/results/" || true
grep -q 'PASS: activation' "$WORK/results/instrumentation.txt"
