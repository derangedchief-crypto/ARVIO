"""Verify the signed combined APK against the pinned host and production APK."""
import hashlib
import io
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path
from manifest import NATIVE_PROCESS, rewrite_manifest, rewrite_resource_package
from player_layout import MENU_LAYOUT, add_home_row
from graphite_theme import apply_graphite, CHROME_LAYOUTS, tag_chrome
from launcher_branding import launcher_artwork

apk, production = map(Path, sys.argv[1:3])
sdk = Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ["ANDROID_HOME"])
bt = sdk / "build-tools/35.0.0"
certificate = "3273d0b0294a689565ab4b0c8ef7e1887e2ca680240718f5521628b5c46328b7"


def identity(file):
    text = subprocess.check_output([bt / "aapt", "dump", "badging", file], text=True)
    match = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", text)
    assert match, "Unreadable APK identity"
    return match[1], int(match[2]), match[3]


old_pkg, old_code, _ = identity(production)
pkg, code, name = identity(apk)
assert old_pkg == "com.arvio.tv.beta", "Unexpected customer reference APK"
assert pkg == old_pkg == "com.arvio.tv.beta", "Private upgrade must retain customer identity"
assert code > old_code, "Private upgrade must increase the installed version code"
for path in (production, apk):
    result = subprocess.check_output([bt / "apksigner", "verify", "--verbose", "--print-certs", path], text=True)
    assert "Signer #1 certificate SHA-256 digest: " + certificate in result, "Release certificate mismatch"
subprocess.run([bt / "zipalign", "-c", "-P", "16", "4", apk], check=True)

base = Path(__file__).resolve().parent / "host/player-v3.apk"
assert hashlib.sha256(base.read_bytes()).hexdigest() == "83358d1299bf28148424ab1031e223ea85315f7d7c989917d3b110305e2c4428"
signature = r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)"
with zipfile.ZipFile(base) as old, zipfile.ZipFile(apk) as new:
    branding = launcher_artwork(production)
    for filename, artwork in branding.items():
        assert new.read(filename) == artwork, "Customer launcher artwork mismatch: " + filename
    assert new.testzip() is None
    original = {n for n in old.namelist() if not re.fullmatch(signature, n, re.I)}
    current = {n for n in new.namelist() if not re.fullmatch(signature, n, re.I)}
    assert current - original == {"assets/arvio-native/arvio-ui.apk", "assets/arvio-native/sha256.txt",
                                  "assets/arvio-native/hub-logo.webp"}
    assert not original - current
    assert new.read("AndroidManifest.xml") == rewrite_manifest(
        old.read("AndroidManifest.xml"), code, name, native_process=NATIVE_PROCESS)
    assert new.read("resources.arsc") == apply_graphite(rewrite_resource_package(old.read("resources.arsc")))
    assert new.read(MENU_LAYOUT) == add_home_row(old.read(MENU_LAYOUT))
    for filename, tag in CHROME_LAYOUTS.items():
        assert new.read(filename) == tag_chrome(old.read(filename), tag)
    assert new.read("assets/arvio-native/hub-logo.webp") == Path(
        "app/src/main/res/drawable-nodpi/arvio_loading_logo.webp").read_bytes()
    for filename in original:
        if filename in branding:
            continue
        if filename in ("AndroidManifest.xml", "resources.arsc", MENU_LAYOUT) or filename in CHROME_LAYOUTS or re.fullmatch(r"classes\d*\.dex", filename):
            continue
        assert old.read(filename) == new.read(filename), "Player payload changed: " + filename
    helper = new.read("classes25.dex")
    assert b"getClassLoadingLock" not in helper
    for marker in (b"PlayerPlaybackGate", b"installHomeButton", b"openHome"):
        assert marker in helper
    payload = new.read("assets/arvio-native/arvio-ui.apk")
    assert hashlib.sha256(payload).hexdigest() == new.read("assets/arvio-native/sha256.txt").decode()
    with zipfile.ZipFile(io.BytesIO(payload)) as ui:
        assert ui.testzip() is None
        dex = b"".join(ui.read(n) for n in ui.namelist() if re.fullmatch(r"classes\d*\.dex", n))
        for marker in (b"Lcom/arflix/tv/embedding/EmbeddedArvio;", b"initializeForEmbedding",
                       b"Ldagger/hilt/android/internal/managers/EmbeddedComponents;"):
            assert marker in dex, "R8 removed embedded entry point"
print(f"PASS: private in-place upgrade identity {pkg}, version {old_code} -> {code}")
print("PASS: customer signing certificate matches; artifact-only distribution")
print("PASS: native process-name compatibility")
print("PASS: embedded entry points, payload digest, player resources/assets, ZIP and alignment")
print("SHA-256:", hashlib.sha256(apk.read_bytes()).hexdigest())
