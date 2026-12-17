#!/usr/bin/env bash
# Runs only against an ephemeral CI emulator. No customer APK is published.
set -euo pipefail
ROOT=integration/tivimate
WORK="$PWD/build/native-diagnostic"
BT="$ANDROID_HOME/build-tools/35.0.0"
mkdir -p "$WORK"/{tools,relocated,logs}
cp "$ROOT/tools/dexlib.jar" "$ROOT/tools/guava.jar" "$WORK/tools/"
python3 "$ROOT/check-tools.py" "$WORK/tools"
java -Xmx2g -cp "$WORK/tools/dexlib.jar:$WORK/tools/guava.jar" \
    "$ROOT/RelocateHost.java" "$ROOT/host/player-v3.apk" "$WORK/relocated"
python3 - <<'PY'
import re,sys,zipfile
import runpy
from pathlib import Path
sys.path.insert(0,"integration/tivimate")
from manifest import rewrite_manifest,rewrite_resource_package
root=Path("build/native-diagnostic")
transform=runpy.run_path("integration/tivimate/diagnostic-manifest.py")["transform"]
for name,relocate,version in (("signer-only",False,1000005332),
                             ("manifest-only",False,1000005332),
                             ("process-name",False,1000005332),
                             ("process-prefix",True,1000005332),
                             ("renamed",True,1000005332),
                             ("renamed-version",True,455),
                             ("normalized-control",False,1000005332),
                             ("metadata-only",False,455),
                             ("package-minimal",False,1000005332)):
    with zipfile.ZipFile("integration/tivimate/host/player-v3.apk") as src, zipfile.ZipFile(root/(name+"-unsigned.apk"),"w") as dst:
        for info in src.infolist():
            if re.fullmatch(r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)",info.filename,re.I):
                continue
            data=src.read(info)
            if name in ("normalized-control","metadata-only","package-minimal") and info.filename=="AndroidManifest.xml":
                data=transform(data,name)
            if relocate or name in ("manifest-only","process-name"):
                if info.filename=="AndroidManifest.xml":
                    data=rewrite_manifest(data,version,"5.3.3" if version==1000005332 else "2.0.138-integration",
                        native_process=("ar.tvplayer.tv" if name=="process-name" else
                                        "com.arvio.tv.i" if name=="process-prefix" else None))
                elif relocate and info.filename=="resources.arsc":
                    data=rewrite_resource_package(data)
                elif relocate and (root/"relocated"/info.filename).is_file():
                    data=(root/"relocated"/info.filename).read_bytes()
            dst.writestr(info,data)
PY
for name in signer-only manifest-only process-name process-prefix renamed renamed-version normalized-control metadata-only package-minimal; do
  "$BT/zipalign" -f -P 16 4 "$WORK/$name-unsigned.apk" "$WORK/$name-aligned.apk"
  "$BT/apksigner" sign --ks "$RUNNER_TEMP/diagnostic.keystore" \
    --ks-key-alias "$RELEASE_KEY_ALIAS" --ks-pass env:RELEASE_KEYSTORE_PASSWORD \
    --key-pass env:RELEASE_KEY_PASSWORD --out "$WORK/$name.apk" "$WORK/$name-aligned.apk"
done
cp "$ROOT/host/player-v3.apk" "$WORK/baseline.apk"
gh run download 49894533226 --repo "$GITHUB_REPOSITORY" \
  --name extreme-hub-tivimate-candidate --dir "$WORK/shipped"
cp "$WORK/shipped/Extreme-Hub-TiviMate.apk" "$WORK/shipped.apk"
python3 - <<'PY'
import re,sys,zipfile
from pathlib import Path
sys.path.insert(0,"integration/tivimate")
from manifest import rewrite_manifest
root=Path("build/native-diagnostic")
with zipfile.ZipFile(root/"shipped.apk") as src, zipfile.ZipFile(root/"combined-prefix-unsigned.apk","w") as dst:
    for info in src.infolist():
        if re.fullmatch(r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)",info.filename,re.I):
            continue
        data=src.read(info)
        if info.filename=="AndroidManifest.xml":
            data=rewrite_manifest(data,455,"2.0.138-integration",native_process="com.arvio.tv.i",
                                  source_package="com.arvio.tv.integration")
        dst.writestr(info,data)
PY
"$BT/zipalign" -f -P 16 4 "$WORK/combined-prefix-unsigned.apk" "$WORK/combined-prefix-aligned.apk"
"$BT/apksigner" sign --ks "$RUNNER_TEMP/diagnostic.keystore" \
  --ks-key-alias "$RELEASE_KEY_ALIAS" --ks-pass env:RELEASE_KEYSTORE_PASSWORD \
  --key-pass env:RELEASE_KEY_PASSWORD --out "$WORK/combined-prefix.apk" "$WORK/combined-prefix-aligned.apk"
adb root
adb wait-for-device
adb push "$WORK/native-startup-snapshot" /data/local/tmp/native-startup-snapshot
adb shell chmod 755 /data/local/tmp/native-startup-snapshot
for name in process-prefix combined-prefix; do
  package=com.arvio.tv.integration
  # These removals affect ONLY the fresh, disposable emulator.
  adb uninstall ar.tvplayer.tv >/dev/null 2>&1 || true
  adb uninstall com.arvio.tv.integration >/dev/null 2>&1 || true
  adb logcat -c
  adb install "$WORK/$name.apk"
  adb shell am start -W -n "$package/ar.tvplayer.tv.ui.MainActivity" > "$WORK/logs/$name-launch.txt"
  # Capture a bounded startup trace, including delayed JNI failure. No polling.
  timeout 80 adb logcat -v threadtime > "$WORK/logs/$name-logcat.txt" || test "$?" = 124
  process=com.arvio.tv.i
  pid="$(adb shell pidof "$process" | tr -d '\r' || true)"
  if [[ "$pid" =~ ^[0-9]+$ ]]; then
    timeout 20 adb shell /data/local/tmp/native-startup-snapshot "$pid" \
      > "$WORK/logs/$name-native-state.txt" 2>&1 || true
    adb shell debuggerd -b "$pid" > "$WORK/logs/$name-native-threads.txt" 2>&1 || true
    adb shell kill -3 "$pid"
    timeout 10 adb logcat -v threadtime > "$WORK/logs/$name-thread-capture.txt" || test "$?" = 124
    adb pull /data/anr "$WORK/logs/$name-anr" || true
  fi
  adb shell dumpsys activity activities > "$WORK/logs/$name-activities.txt"
  adb shell screencap -p /sdcard/native-diagnostic.png
  adb pull /sdcard/native-diagnostic.png "$WORK/logs/$name.png"
  adb shell am force-stop "$package"
done
python3 - <<'PY'
import re
from pathlib import Path
root=Path("build/native-diagnostic/logs")
for name in ("process-prefix","combined-prefix"):
    if not (root/(name+"-logcat.txt")).exists():
        continue
    text=(root/(name+"-logcat.txt")).read_text(errors="replace")
    matches=[line for line in text.splitlines() if any(t in line for t in (
        "JNI_ERR","JNI_OnLoad","libavutil.so","FATAL EXCEPTION","ARVIO"))]
    (root/(name+"-summary.txt")).write_text("\n".join(matches)+"\n")
    print(name+":",len(matches),"relevant log lines (diagnostic observations, not a runtime pass)")
PY
