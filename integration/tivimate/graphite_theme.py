"""Graphite experiment: native palette overlays and native light-focus contrast.

Only typed resource values change; IDs, layouts and native code stay stable.
This branch deliberately pins the player's palette choices to the experiment.
"""
import struct
from manifest import StringPool, u16, u32, put32

CHROME_LAYOUTS = {
    "res/layout/APKTOOL_RENAMED_0x7f0e0058.xml": "hub_graphite_guide",
    "res/layout/APKTOOL_RENAMED_0x7f0e0069.xml": "hub_graphite_banner",
    "res/layout/APKTOOL_RENAMED_0x7f0e0068.xml": "hub_graphite_controls",
}


def tag_chrome(data, tag):
    """Tag existing roots for presentation hooks without altering binding IDs."""
    chunks, pool = [], None
    pos = u16(data, 2)
    tagged = False
    while pos < len(data):
        chunk = bytearray(data[pos:pos + u32(data, pos + 4)])
        kind = u16(chunk, 0)
        if kind == 1:
            pool = StringPool(chunk)
            tag_name = len(pool.strings)
            pool.strings.extend(["tag", tag])
            chunks.append(pool.encode())
        elif kind == 0x180:
            count = (len(chunk) - 8) // 4
            chunk.extend(b"\0" * ((tag_name + 1 - count) * 4))
            put32(chunk, 8 + tag_name * 4, 0x010100d1)
            put32(chunk, 4, len(chunk))
            ids = [u32(chunk, i) for i in range(8, len(chunk), 4)]
            chunks.append(chunk)
        elif kind == 0x102 and not tagged:
            start, stride, count = 16 + u16(chunk, 24), u16(chunk, 26), u16(chunk, 28)
            assert stride == 20
            namespace = pool.strings.index("http://schemas.android.com/apk/res/android")
            attr = struct.pack("<IIIHBBI", namespace, tag_name, tag_name + 1, 8, 0, 3, tag_name + 1)
            index = next((i for i in range(count)
                          if ids[u32(chunk, start + i * stride + 4)] > 0x010100d1), count)
            chunk[start + index * stride:start + index * stride] = attr
            for field in (30, 32, 34):
                old = u16(chunk, field)
                if old > index:
                    struct.pack_into("<H", chunk, field, old + 1)
            struct.pack_into("<H", chunk, 28, count + 1)
            put32(chunk, 4, len(chunk))
            chunks.append(chunk)
            tagged = True
        else:
            chunks.append(chunk)
        pos += u32(data, pos + 4)
    assert tagged
    body = b"".join(chunks)
    return struct.pack("<HHI", 3, 8, len(body) + 8) + body

PANEL, BACKGROUND, SURFACE = 0xff202224, 0xff151617, 0xff2b2d30
FOCUS, INK, TEXT, MUTED = 0xfff1f0e9, 0xff161719, 0xfff3f2ef, 0xffa4a6aa


def entries(data):
    package = u16(data, 2)
    while package < len(data):
        end = package + u32(data, package + 4)
        if u16(data, package) == 0x200:
            package_id = u32(data, package + 8)
            chunk = package + u16(data, package + 2)
            while chunk < end:
                if u16(data, chunk) == 0x201:
                    type_id, flags = data[chunk + 8:chunk + 10]
                    count = u32(data, chunk + 12)
                    start = chunk + u32(data, chunk + 16)
                    offsets = chunk + u16(data, chunk + 2)
                    for index in range(count):
                        if flags & 1:
                            entry_id, delta = struct.unpack_from("<HH", data, offsets + index * 4)
                            delta *= 4
                        elif flags & 2:
                            delta = u16(data, offsets + index * 2)
                            if delta == 0xffff:
                                continue
                            entry_id, delta = index, delta * 4
                        else:
                            delta = u32(data, offsets + index * 4)
                            if delta == 0xffffffff:
                                continue
                            entry_id = index
                        pos = start + delta
                        yield package_id << 24 | type_id << 16 | entry_id, pos
                chunk += u32(data, chunk + 4)
        package = end


def apply_graphite(data):
    result = bytearray(data)
    changed = set()

    def value(pos, color, kind=0x1c):
        result[pos + 3] = kind
        put32(result, pos + 4, color)

    for resource, pos in entries(data):
        flags = u16(data, pos + 2)
        if 0x7f140493 <= resource <= 0x7f1404a2:
            palette = {0x7f040131: 0xffb7b9bc, 0x7f040132: FOCUS, 0x7f040171: FOCUS}
        elif 0x7f1404a3 <= resource <= 0x7f1404b4:
            palette = {0x7f040133: PANEL, 0x7f040134: BACKGROUND, 0x7f040136: SURFACE}
        elif resource in (0x7f1404b6, 0x7f1404b7):
            # Match the player's native light-selection overlay, with warm ink.
            palette = {0x7f040140: 0, 0x7f040141: INK, 0x7f040142: INK,
                       0x7f040143: INK, 0x7f040144: 0xc0161719, 0x7f040145: INK,
                       0x7f040146: INK, 0x7f040147: 0xc0161719, 0x7f040148: INK,
                       0x7f040171: FOCUS}
        else:
            palette = None
        if palette is not None:
            assert flags & 1 and not flags & 8
            count = u32(data, pos + 12)
            for i in range(count):
                item = pos + u16(data, pos) + i * 12
                key = u32(data, item)
                if key in palette:
                    value(item + 4, palette[key])
                    changed.add(resource)
                elif resource in (0x7f1404b6, 0x7f1404b7) and key in (0x7f040161, 0x7f040162):
                    value(item + 4, 0x7f060463 if key == 0x7f040161 else 0x7f060464, 1)
        elif resource in (0x7f060374, 0x7f06047c, 0x7f060100):
            assert not flags & 9
            value(pos + u16(data, pos), {0x7f060374: TEXT, 0x7f06047c: MUTED, 0x7f060100: FOCUS}[resource])
            changed.add(resource)
    assert {0x7f1404a9, 0x7f1404b6, 0x7f060374} <= changed, "Pinned theme resources not found"
    return bytes(result)
