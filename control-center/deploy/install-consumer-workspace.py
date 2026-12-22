#!/usr/bin/env python3
"""Publish the reviewed consumer workspace using immutable, versioned assets."""
import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import tempfile

VERSION = "0.45.0"
PREVIOUS_VERSION = "0.44.0"
ENROLLMENT_BASELINE = "750cd09092047bf99af3278c005875448d0efac4348eb26acfe4f93ae72ad4db"


def normalize(html):
    html = re.sub(r"(?<=\?v=)[0-9.]+", "VERSION", html)
    html = re.sub(r'(name="control-version" content=")[0-9.]+', r"\1VERSION", html)
    return re.sub(r"Version [0-9.]+", "Version VERSION", html)


def atomic(path, content):
    stat = path.stat()
    temporary = path.with_name(path.name + ".consumer-next")
    try:
        temporary.write_bytes(content)
        os.chmod(temporary, stat.st_mode & 0o777)
        os.chown(temporary, stat.st_uid, stat.st_gid)
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def install(source, baseline, site, backups, apply=False):
    current = (site / "VERSION").read_text().strip()
    if current != PREVIOUS_VERSION:
        raise ValueError("Expected deployed " + PREVIOUS_VERSION + "; recapture and review a changed site.")
    index = site / "public/index.html"
    original = index.read_bytes()
    enrollment = site / "src/Enrollment.php"
    original_enrollment = enrollment.read_bytes()
    if hashlib.sha256(original_enrollment).hexdigest() != ENROLLMENT_BASELINE:
        raise ValueError("Enrollment service changed since review.")
    updated_enrollment = (source / "src/Enrollment.php").read_bytes()
    if normalize(original.decode()) != normalize((baseline / "index.html").read_text()):
        raise ValueError("The live HTML shell changed since review.")
    manifest = json.loads((baseline / "manifest.json").read_text())
    for url, digest in manifest.items():
        path = site / "public" / url.lstrip("/")
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError("Reviewed live asset changed: " + url)
    html = (source / "public/index.html").read_text()
    assets = re.findall(r'(?:href|src)="/assets/([a-z0-9-]+\.(?:css|js))\?v=[0-9.]+"', html)
    if len(assets) != len(set(assets)) or not {"experience.css", "app.js", "connection-center.js", "customer-hub.js", "workspace-search.js"} <= set(assets):
        raise ValueError("Unexpected source entry assets.")
    payload = {name: (source / "public/assets" / name).read_bytes() for name in assets}
    for name in ["InterVariable.woff2", "Inter-LICENSE.txt"]:
        payload[name] = (source / "public/assets" / name).read_bytes()
    html = html.replace("/assets/", "/assets/experience-" + VERSION + "/")
    html = re.sub(r"(?<=\?v=)[0-9.]+", VERSION, html)
    html = re.sub(r'(name="control-version" content=")[0-9.]+', lambda m: m[1] + VERSION, html)
    html = re.sub(r"Version [0-9.]+", "Version " + VERSION, html)
    target = site / "public/assets" / ("experience-" + VERSION)
    if target.exists():
        raise ValueError("Immutable release directory already exists; review it before retrying.")
    if not apply:
        return {"checked": True, "assets": len(payload), "version": VERSION, "applied": False}
    backup = backups / datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S%fZ")
    backup.mkdir(parents=True, mode=0o700)
    shutil.copy2(index, backup / "index.html")
    shutil.copy2(site / "VERSION", backup / "VERSION")
    shutil.copy2(enrollment, backup / "Enrollment.php")
    (backup / "release.json").write_text(json.dumps({"assets": str(target), "previous_version": current}))
    stage = Path(tempfile.mkdtemp(prefix=".consumer-stage-", dir=target.parent))
    try:
        os.chmod(stage, 0o755)
        for name, content in payload.items():
            (stage / name).write_bytes(content)
            os.chmod(stage / name, 0o644)
        os.replace(stage, target)
        atomic(enrollment, updated_enrollment)
        atomic(index, html.encode())
        atomic(site / "VERSION", (VERSION + "\n").encode())
    except Exception:
        atomic(index, original)
        atomic(enrollment, original_enrollment)
        atomic(site / "VERSION", (backup / "VERSION").read_bytes())
        raise
    finally:
        if stage.exists():
            shutil.rmtree(stage)
    return {"applied": True, "version": VERSION, "assets": len(payload), "backup": str(backup)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--site", required=True)
    parser.add_argument("--baseline", required=True)
    parser.add_argument("--backup-root", default="/root/control-consumer-backups")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    print(json.dumps(install(Path(__file__).resolve().parents[1], Path(args.baseline), Path(args.site), Path(args.backup_root), args.apply)))
