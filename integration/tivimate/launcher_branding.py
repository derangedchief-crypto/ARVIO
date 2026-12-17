"""Reuse customer launcher artwork verbatim, not the player's or source defaults."""
import os
import re
import subprocess
import zipfile
from pathlib import Path


def launcher_artwork(production):
    sdk = Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ["ANDROID_HOME"])
    dump = subprocess.check_output(
        [sdk / "build-tools/35.0.0/aapt", "dump", "--values", "resources", production],
        text=True, errors="replace",
    )
    resources = {}
    config, name = "", None
    for line in dump.splitlines():
        match = re.match(r"\s+config ([^:]*):", line)
        if match:
            config = match[1]
        match = re.match(r"\s+resource 0x[0-9a-f]+ \S+:(mipmap/ic_launcher(?:_round)?|drawable/app_banner):", line)
        if match:
            name = match[1]
        elif "resource " in line:
            name = None
        value = re.search(r'\(string8?\) "(res/[^"]+)"', line)
        if name and value:
            resources[name, config] = value[1]
            name = None
    with zipfile.ZipFile(production) as source:
        result = {}
        for density in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"):
            path = resources["mipmap/ic_launcher_round", density]
            result[f"res/mipmap-{density}/ic_launcher_round.png"] = source.read(path)
        result["res/mipmap-xhdpi/ic_launcher.png"] = source.read(resources["mipmap/ic_launcher", "xhdpi"])
        result["res/mipmap-xhdpi/banner.png"] = source.read(resources["drawable/app_banner", "xhdpi"])
        return result
