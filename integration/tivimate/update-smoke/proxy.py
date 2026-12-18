"""Emulator-only HTTPS fixture. No release, tag, or customer endpoint writes."""
import json
import os
from pathlib import Path
from mitmproxy import http

ROOT = Path(os.environ["UPDATE_SMOKE_WORK"])


def request(flow):
    url = flow.request.pretty_url
    if url == "https://api.github.com/repos/derangedchief-crypto/ARVIO/releases/latest":
        state = json.loads((ROOT / "feed.json").read_text())
        version = state["version"]
        filename = state["apk"]
        body = {
            "tag_name": "v"+version, "name": "Extreme TV "+version,
            "body": "Private emulator update verification",
            "draft": False, "prerelease": False,
            "assets": [{
                "name": "ExtremeTV-"+version+".apk",
                "browser_download_url": "https://github.com/derangedchief-crypto/ARVIO/releases/download/v"+
                    version+"/ExtremeTV-"+version+".apk",
                "size": (ROOT / filename).stat().st_size,
            }],
        }
        flow.response = http.Response.make(200, json.dumps(body).encode(), {"Content-Type": "application/json"})
        with (ROOT / "requests.txt").open("a") as out:
            out.write("metadata "+version+"\n")
    elif url.startswith("https://github.com/derangedchief-crypto/ARVIO/releases/download/v"):
        state = json.loads((ROOT / "feed.json").read_text())
        expected = "/v"+state["version"]+"/ExtremeTV-"+state["version"]+".apk"
        if not flow.request.path.endswith(expected):
            return
        flow.response = http.Response.make(200, (ROOT / state["apk"]).read_bytes(),
            {"Content-Type": "application/vnd.android.package-archive"})
        with (ROOT / "requests.txt").open("a") as out:
            out.write("download "+state["version"]+"\n")
