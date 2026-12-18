"""Create a signed-later forward-version fixture from the exact candidate."""
import re
import sys
import zipfile
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from manifest import StringPool, u16, u32, put32, NONE

source, target = sys.argv[1:3]
with zipfile.ZipFile(source) as old, zipfile.ZipFile(target, "w") as new:
    for item in old.infolist():
        if re.fullmatch(r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)", item.filename, re.I):
            continue
        data = old.read(item)
        if item.filename == "AndroidManifest.xml":
            chunks, pos = [], 8
            while pos < len(data):
                chunk = bytearray(data[pos:pos+u32(data, pos+4)])
                if u16(chunk, 0) == 1:
                    pool = StringPool(chunk)
                chunks.append(chunk)
                pos += len(chunk)
            for chunk in chunks:
                if u16(chunk, 0) != 0x102 or pool.strings[u32(chunk, 20)] != "manifest":
                    continue
                for i in range(u16(chunk, 28)):
                    p = 16+u16(chunk, 24)+i*u16(chunk, 26)
                    name = pool.strings[u32(chunk, p+4)]
                    if name == "versionCode":
                        put32(chunk, p+16, u32(chunk, p+16)+1)
                    if name == "versionName":
                        index = pool.index("2.0.140-beta")
                        put32(chunk, p+8, index)
                        put32(chunk, p+16, index)
            import struct
            payload = b"".join(pool.encode() if u16(c, 0) == 1 else c for c in chunks)
            data = struct.pack("<HHI", 3, 8, len(payload)+8)+payload
        new.writestr(item, data)
