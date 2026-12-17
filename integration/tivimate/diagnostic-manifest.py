"""Independent manifest controls for the disposable emulator, never phone builds."""
import struct
from manifest import StringPool, u16, u32, put32, NONE


def transform(data, variant):
    chunks, pool = [], None
    pos = u16(data, 2)
    while pos < len(data):
        size = u32(data, pos + 4)
        assert size >= 8
        chunk = bytearray(data[pos:pos + size])
        if u16(chunk, 0) == 1:
            pool = StringPool(chunk)
        chunks.append(chunk)
        pos += size
    assert pool is not None
    changes = []
    for chunk in chunks:
        if u16(chunk, 0) != 0x102:
            continue
        tag = pool.strings[u32(chunk, 20)]
        start, stride, count = 16 + u16(chunk, 24), u16(chunk, 26), u16(chunk, 28)
        for i in range(count):
            p = start + i * stride
            attr = pool.strings[u32(chunk, p + 4)]
            value = u32(chunk, p + 16)
            text = pool.strings[value] if chunk[p + 15] == 3 else None
            replacement = None
            # Identical component-name normalization in every control.
            if attr in ("name", "targetActivity", "backupAgent", "appComponentFactory") and text and text.startswith("."):
                replacement = "ar.tvplayer.tv" + text
            if variant == "package-minimal" and (tag, attr) == ("manifest", "package"):
                replacement = "com.arvio.tv.integration"
            if variant == "metadata-only":
                if (tag, attr) == ("application", "label"):
                    replacement = "Hub + TV Test"
                elif (tag, attr) == ("manifest", "versionName"):
                    replacement = "2.0.138-integration"
                elif (tag, attr) in (("manifest", "versionCode"), ("uses-sdk", "minSdkVersion")):
                    put32(chunk, p + 8, NONE)
                    chunk[p + 15] = 0x10
                    put32(chunk, p + 16, 455 if attr == "versionCode" else 26)
                    changes.append((tag, attr))
            if replacement is not None:
                index = pool.index(replacement)
                put32(chunk, p + 8, index)
                chunk[p + 15] = 3
                put32(chunk, p + 16, index)
                changes.append((tag, attr))
    payload = b"".join(pool.encode() if u16(c, 0) == 1 else c for c in chunks)
    print(variant, "manifest changes:", changes)
    return struct.pack("<HHI", 3, 8, len(payload) + 8) + payload
