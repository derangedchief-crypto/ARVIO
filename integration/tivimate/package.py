"""Create the unsigned combined Hub candidate. No signing keys are read here."""
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path
from manifest import NATIVE_PROCESS, rewrite_manifest, rewrite_resource_package
from player_layout import MENU_LAYOUT, add_home_row
from graphite_theme import apply_graphite, CHROME_LAYOUTS, tag_chrome
from launcher_branding import launcher_artwork

BASE_SHA = "83358d1299bf28148424ab1031e223ea85315f7d7c989917d3b110305e2c4428"
root = Path(__file__).resolve().parent
base = root / "host/player-v3.apk"
embedded, work = map(Path, sys.argv[1:3])
version, name = int(sys.argv[3]), sys.argv[4]
assert version > 453
assert hashlib.sha256(base.read_bytes()).hexdigest() == BASE_SHA
signature = r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)"
changes = {}
branding = launcher_artwork(work / "production/ExtremeTV.apk")
with zipfile.ZipFile(base) as source, zipfile.ZipFile(work / "combined-unsigned.apk", "w") as target:
    for info in source.infolist():
        if re.fullmatch(signature, info.filename, re.I):
            continue
        old = source.read(info)
        new = old
        if info.filename in branding:
            new = branding[info.filename]
        elif info.filename == "AndroidManifest.xml":
            new = rewrite_manifest(old, version, name, native_process=NATIVE_PROCESS)
        elif info.filename == "resources.arsc":
            new = apply_graphite(rewrite_resource_package(old))
        elif info.filename == MENU_LAYOUT:
            new = add_home_row(old)
        elif info.filename in CHROME_LAYOUTS:
            new = tag_chrome(old, CHROME_LAYOUTS[info.filename])
        elif info.filename == "classes25.dex":
            new = (work / "helper/classes.dex").read_bytes()
        elif (work / "relocated" / info.filename).is_file():
            new = (work / "relocated" / info.filename).read_bytes()
        if old != new:
            changes[info.filename] = hashlib.sha256(new).hexdigest()
        target.writestr(info, new)
    target.write(embedded, "assets/arvio-native/arvio-ui.apk", compress_type=zipfile.ZIP_STORED)
    target.writestr("assets/arvio-native/sha256.txt", hashlib.sha256(embedded.read_bytes()).hexdigest())
    target.write(root.parent.parent / "app/src/main/res/drawable-nodpi/arvio_loading_logo.webp",
                 "assets/arvio-native/hub-logo.webp")
(work / "host-changes.json").write_text(json.dumps(changes, indent=2) + "\n")
print("Packaged Hub identity, embedded runtime and relocated player")
