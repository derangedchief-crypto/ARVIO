"""Drive the real updater and Android installer from outside the replaced app."""
import json
import os
from pathlib import Path
import subprocess
import time
import xml.etree.ElementTree as ET

ROOT = Path(os.environ["UPDATE_SMOKE_WORK"])
PKG = "com.arvio.tv.beta"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, stderr=subprocess.STDOUT)


def snapshot(label):
    with (ROOT / (label+".png")).open("wb") as out:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=out, check=True)
    (ROOT / (label+".xml")).write_text(adb("shell", "cat", "/sdcard/update-window.xml"))


def tree():
    adb("shell", "uiautomator", "dump", "/sdcard/update-window.xml")
    return ET.fromstring(adb("shell", "cat", "/sdcard/update-window.xml"))


def wait_text(text, timeout=90):
    end = time.monotonic()+timeout
    while time.monotonic() < end:
        try:
            root = tree()
            for node in root.iter("node"):
                if (text == "Update" and node.get("package") == "com.google.android.packageinstaller"
                        and node.get("resource-id") == "android:id/button1"
                        and node.get("text", "").casefold() in ("install", "update")
                        and node.get("enabled") == "true"):
                    return node
                if node.get("text", "").strip().casefold() == text.casefold():
                    return node
            if text == "Update":
                # Android 11 may kill the old app when this permission changes;
                # its persisted requirement correctly returns to Update now.
                for node in root.iter("node"):
                    if node.get("text") == "Update now":
                        import re
                        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.attrib["bounds"]))
                        adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                        break
        except (ET.ParseError, subprocess.CalledProcessError):
            pass
        time.sleep(1)
    snapshot("failure-"+text.replace(" ", "-"))
    raise AssertionError("Timed out waiting for "+text)


def tap(text, timeout=90):
    import re
    node = wait_text(text, timeout)
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.attrib["bounds"]))
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))


def launch():
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")


def installed_version():
    import re
    result = adb("shell", "dumpsys", "package", PKG)
    return re.search(r"versionName=(\S+)", result)[1]


def feed(version, apk):
    (ROOT / "feed.json").write_text(json.dumps({"version": version, "apk": apk}))


def upgrade(version, apk, label, permission=False, cancel=False):
    feed(version, apk)
    launch()
    wait_text("Update required")
    snapshot(label+"-required")
    adb("shell", "input", "keyevent", "4")
    wait_text("Update required", 10)
    tap("Update now")
    # Exercise missing install permission, then Android's confirmation UI.
    if permission:
        wait_text("Allow installation", 180)
        snapshot(label+"-permission")
        tap("Allow installation")
        time.sleep(2)
        adb("shell", "appops", "set", PKG, "REQUEST_INSTALL_PACKAGES", "allow")
        adb("shell", "input", "keyevent", "4")
    if cancel:
        wait_text("Update", 180)
        snapshot(label+"-confirmation")
        tap("Cancel")
        wait_text("Update required")
        snapshot(label+"-cancelled-still-required")
        tap("Retry update")
    tap("Update", 180)
    end = time.monotonic()+120
    while time.monotonic() < end and installed_version() != version+"-beta":
        time.sleep(1)
    assert installed_version() == version+"-beta", "Installer did not replace the app"
    reopen = "automatic"
    end = time.monotonic()+60
    while time.monotonic() < end:
        root = tree()
        if any(n.get("package") == PKG for n in root.iter("node")):
            break
        time.sleep(1)
    else:
        snapshot(label+"-failed-reopen")
        reopen = "manual launcher (automatic reopen FAILED)"
        with (ROOT / "reopen-failures.txt").open("a") as out:
            out.write(label+": automatic reopening failed\n")
        launch()
        end = time.monotonic()+60
        while time.monotonic() < end:
            if any(n.get("package") == PKG for n in tree().iter("node")):
                break
            time.sleep(1)
        else:
            raise AssertionError("Updated app also failed to open from launcher")
    time.sleep(5)
    assert not any(n.get("text") == "Update required" for n in tree().iter("node")), "Update gate stayed locked"
    snapshot(label+"-reopened")
    assert "update-preservation" in adb("shell", "cat", "/data/data/"+PKG+"/files/update-sentinel")
    assert adb("shell", "stat", "-c", "%u", "/data/data/"+PKG).strip() == uid
    requests = (ROOT / "requests.txt").read_text()
    assert "metadata "+version in requests and "download "+version in requests
    with (ROOT / "result.txt").open("a") as out:
        out.write("PASS: "+label+" metadata, mandatory gate, Back blocked, download, system install, UID/data retention; reopen="+reopen+"\n")


feed("2.0.137", "candidate.apk")
subprocess.run(["adb", "install", str(ROOT / "production.apk")], check=True)
launch()
time.sleep(15)
adb("shell", "am", "force-stop", PKG)
adb("shell", "mkdir", "-p", "/data/data/"+PKG+"/files")
adb("shell", "sh", "-c", "'echo update-preservation > /data/data/"+PKG+"/files/update-sentinel'")
uid = adb("shell", "stat", "-c", "%u", "/data/data/"+PKG).strip()
adb("shell", "appops", "set", PKG, "REQUEST_INSTALL_PACKAGES", "deny")
upgrade("2.0.139", "candidate.apk", "customer-to-combined", permission=True)
upgrade("2.0.140", "next.apk", "combined-to-next", cancel=True)
assert not (ROOT / "reopen-failures.txt").exists(), "Update hops tested, but automatic reopen failures remain"
