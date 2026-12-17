"""Disposable fake Xtream endpoint: no account or customer traffic."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
import json
import time
from pathlib import Path
from datetime import datetime, timedelta, timezone


class Fixture(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        if urlparse(self.path).path.startswith("/live/"):
            video = Path("build/tivimate/smoke/demo.ts")
            self.send_response(200)
            self.send_header("Content-Type", "video/mp2t")
            self.end_headers()
            try:
                while True:
                    with video.open("rb") as stream:
                        while packet := stream.read(188 * 100):
                            self.wfile.write(packet)
                            self.wfile.flush()
                            time.sleep(.025)
            except (BrokenPipeError, ConnectionResetError):
                return
        if urlparse(self.path).path == "/xmltv.php":
            now = datetime.now(timezone.utc)
            start = (now - timedelta(hours=1)).strftime("%Y%m%d%H%M%S +0000")
            stop = (now + timedelta(hours=2)).strftime("%Y%m%d%H%M%S +0000")
            data = (f'<?xml version="1.0" encoding="UTF-8"?><tv>'
                    f'<channel id="fixture"><display-name>Fixture channel</display-name></channel>'
                    f'<programme start="{start}" stop="{stop}" channel="fixture">'
                    f'<title>Hub guide fixture</title><desc>Native EPG verification</desc></programme></tv>').encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/xml")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return
        query = parse_qs(urlparse(self.path).query)
        action = query.get("action", [""])[0]
        if action == "":
            body = {
                "user_info": {"username": query.get("username", ["fixture"])[0], "password": "fixture",
                              "auth": 1, "status": "Active", "exp_date": "2147483647",
                              "is_trial": "0", "active_cons": "0", "max_connections": "1",
                              "created_at": "1700000000", "allowed_output_formats": ["ts"]},
                "server_info": {"url": "127.0.0.1", "port": "8765", "https_port": "8765",
                                "server_protocol": "http", "timezone": "UTC",
                                "timestamp_now": 1797500000, "time_now": "2026-12-17 12:00:00"},
            }
        elif action == "get_live_categories":
            body = [{"category_id": "1", "category_name": "Fixture", "parent_id": 0}]
        elif action == "get_live_streams":
            body = [{"num": 1, "name": "Fixture channel", "stream_type": "live", "stream_id": 1,
                     "stream_icon": "", "epg_channel_id": "fixture", "added": "1700000000",
                     "category_id": "1", "custom_sid": "", "tv_archive": 0,
                     "direct_source": "", "tv_archive_duration": 0}]
        else:
            body = []
        data = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


ThreadingHTTPServer(("127.0.0.1", 8765), Fixture).serve_forever()
