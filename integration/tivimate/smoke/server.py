"""Disposable fake Xtream endpoint: no account or customer traffic."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
import json
import time
from pathlib import Path
import struct
import zlib

CHANNELS = [
    ("WORLD", "Wild Horizons", "Ocean Stories", "Earth After Dark"),
    ("CINEMA", "The Last Journey", "Night Premiere", "Behind the Scenes"),
    ("SPORT ONE", "Matchday Live", "Championship", "Highlights"),
    ("DISCOVERY", "Hidden Worlds", "Inside Science", "Future Cities"),
    ("NEWS 24", "Evening Report", "The Briefing", "World Tonight"),
    ("MUSIC", "Live Sessions", "After Hours", "On Stage"),
]
EXTRA_CATEGORIES = ["World cinema", "Live concerts", "Family entertainment",
                    "Science and technology", "Travel and adventure", "Classic films",
                    "Regional television", "International documentaries"]
CHANNELS += [(name.upper(), "Preview programme", "Up next", "Later tonight")
             for name in EXTRA_CATEGORIES]


def logo_png(number):
    # Tiny generated channel-logo fixture; no external image dependencies.
    glyphs = ["10001100011000110101101011101110001", "01111100001000010000100001000001111",
              "01111100001000001110000010000111110", "11110100011000110001100011000111110",
              "10001110011010110011100011000110001", "10001110111010110101100011000110001"]
    glyph = glyphs[(number-1) % len(glyphs)]
    rows = bytearray()
    for y in range(64):
        rows.append(0)
        for x in range(64):
            gx, gy = (x-17)//6, (y-11)//6
            bright = 0 <= gx < 5 and 0 <= gy < 7 and glyph[gy*5+gx] == "1"
            rows.extend((230, 232, 229) if bright else (48, 53, 57))
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind+data))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB",64,64,8,2,0,0,0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")
from datetime import datetime, timedelta, timezone


class Fixture(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        path = urlparse(self.path).path
        if path.startswith("/logo/"):
            data = logo_png(int(path.rsplit("/", 1)[1].split(".")[0]))
            self.send_response(200)
            self.send_header("Content-Type", "image/png")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return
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
            start = now.replace(minute=0, second=0, microsecond=0)
            xml = ['<?xml version="1.0" encoding="UTF-8"?><tv>']
            for index, channel in enumerate(CHANNELS, 1):
                xml.append(f'<channel id="fixture{index}"><display-name>{channel[0]}</display-name></channel>')
                for j, title in enumerate(channel[1:]):
                    begin = (start + timedelta(hours=j)).strftime("%Y%m%d%H%M%S +0000")
                    stop = (start + timedelta(hours=j+1)).strftime("%Y%m%d%H%M%S +0000")
                    xml.append(f'<programme start="{begin}" stop="{stop}" channel="fixture{index}">'
                               f'<title>{title}</title><desc>Extreme Hub guide preview · local test channel</desc></programme>')
            data = ("".join(xml) + "</tv>").encode()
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
            body = [{"category_id": str(i), "category_name": name, "parent_id": 0}
                    for i, name in enumerate(["Entertainment", "Sport", "News"] + EXTRA_CATEGORIES, 1)]
        elif action == "get_live_streams":
            body = [{"num": i, "name": channel[0], "stream_type": "live", "stream_id": i,
                     "stream_icon": f"http://127.0.0.1:8765/logo/{i}.png", "epg_channel_id": f"fixture{i}", "added": "1700000000",
                     "category_id": str(i-3) if i > 6 else "2" if i == 3 else "3" if i == 5 else "1",
                     "custom_sid": "", "tv_archive": 0,
                     "direct_source": "", "tv_archive_duration": 0} for i, channel in enumerate(CHANNELS, 1)]
        else:
            body = []
        data = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


ThreadingHTTPServer(("127.0.0.1", 8765), Fixture).serve_forever()
