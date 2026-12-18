#!/usr/bin/env bash
set -euo pipefail
export UPDATE_SMOKE_WORK="$PWD/build/update-smoke"
mkdir -p "$UPDATE_SMOKE_WORK"
cp build/tivimate/Extreme-Hub-TiviMate.apk "$UPDATE_SMOKE_WORK/candidate.apk"
cp build/tivimate/production/ExtremeTV.apk "$UPDATE_SMOKE_WORK/production.apk"
BT="$ANDROID_HOME/build-tools/35.0.0"
python3 integration/tivimate/update-smoke/next_apk.py \
  "$UPDATE_SMOKE_WORK/candidate.apk" "$UPDATE_SMOKE_WORK/next-unsigned.apk"
"$BT/zipalign" -f -P 16 4 "$UPDATE_SMOKE_WORK/next-unsigned.apk" "$UPDATE_SMOKE_WORK/next-aligned.apk"
"$BT/apksigner" sign --ks app/release.keystore --ks-key-alias "$RELEASE_KEY_ALIAS" \
  --ks-pass env:RELEASE_KEYSTORE_PASSWORD --key-pass env:RELEASE_KEY_PASSWORD \
  --out "$UPDATE_SMOKE_WORK/next.apk" "$UPDATE_SMOKE_WORK/next-aligned.apk"
for apk in production candidate next; do
  "$BT/apksigner" verify --verbose --print-certs "$UPDATE_SMOKE_WORK/$apk.apk" > "$UPDATE_SMOKE_WORK/$apk-signer.txt"
  grep -q 'certificate SHA-256 digest: 3273d0b0294a689565ab4b0c8ef7e1887e2ca680240718f5521628b5c46328b7' "$UPDATE_SMOKE_WORK/$apk-signer.txt"
done
python3 -m venv build/update-proxy
build/update-proxy/bin/pip -q install 'mitmproxy==11.0.2'
build/update-proxy/bin/mitmdump --set confdir="$UPDATE_SMOKE_WORK/ca" \
  --listen-host 0.0.0.0 --listen-port 8080 \
  --set flow_detail=0 -s integration/tivimate/update-smoke/proxy.py \
  > "$UPDATE_SMOKE_WORK/proxy.log" 2>&1 &
proxy=$!
trap 'adb logcat -d > "$UPDATE_SMOKE_WORK/logcat.txt"; kill "$proxy" || true' EXIT
for n in $(seq 1 30); do
  test -s "$UPDATE_SMOKE_WORK/ca/mitmproxy-ca-cert.pem" && break
  sleep 1
done
cert="$UPDATE_SMOKE_WORK/ca/mitmproxy-ca-cert.pem"
hash=$(openssl x509 -in "$cert" -subject_hash_old -noout)
adb root
adb wait-for-device
adb push "$cert" "/data/local/tmp/$hash.0"
# Trust the private fixture only inside this disposable emulator. Neither APK
# receives test URLs, trust overrides, or a different signing identity.
adb shell 'mkdir -p /data/local/tmp/update-cacerts'
adb shell 'cp /system/etc/security/cacerts/* /data/local/tmp/update-cacerts/'
adb shell "cp /data/local/tmp/$hash.0 /data/local/tmp/update-cacerts/"
adb shell 'mount -t tmpfs tmpfs /system/etc/security/cacerts'
adb shell 'cp /data/local/tmp/update-cacerts/* /system/etc/security/cacerts/'
adb shell 'chmod 644 /system/etc/security/cacerts/*; chown root:root /system/etc/security/cacerts/*; chcon u:object_r:system_file:s0 /system/etc/security/cacerts/*'
if adb shell test -d /apex/com.android.conscrypt/cacerts; then
  # Android 14+ processes inherit Conscrypt's mount namespace from zygote.
  adb shell 'for pid in $(pidof zygote zygote64); do nsenter --mount=/proc/$pid/ns/mnt -- mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts; done'
fi
adb shell settings put global http_proxy 10.0.2.2:8080
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
adb logcat -c
python3 integration/tivimate/update-smoke/drive.py
