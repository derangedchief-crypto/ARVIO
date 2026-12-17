"""Add Home to the pinned player's native side-menu layout."""
import struct
from manifest import StringPool, u16, u32, put32

MENU_LAYOUT = "res/layout/APKTOOL_RENAMED_0x7f0e001c.xml"
HOME_ID = 0x7f0b07fe
SEARCH_ID = 0x7f0b0213


def add_home_row(data):
    chunks, pool, ids = [], None, None
    pos = u16(data, 2)
    while pos < len(data):
        size = u32(data, pos + 4)
        assert size >= 8 and pos + size <= len(data)
        c = bytearray(data[pos:pos + size])
        if u16(c, 0) == 1:
            pool = StringPool(c)
        elif u16(c, 0) == 0x180:
            ids = list(struct.unpack_from("<" + "I" * ((size - 8)//4), c, 8))
        chunks.append(c)
        pos += size
    assert pool is not None and ids is not None

    def attrs(c):
        start, stride = 16 + u16(c, 24), u16(c, 26)
        return {ids[u32(c, start+i*stride+4)] if u32(c, start+i*stride+4) < len(ids) else 0:
                start+i*stride for i in range(u16(c, 28))}

    for index, c in enumerate(chunks):
        if u16(c, 0) != 0x102 or pool.strings[u32(c, 20)] != "include":
            continue
        a = attrs(c)
        if 0x010100d0 not in a or u32(c, a[0x010100d0]+16) != SEARCH_ID:
            continue
        assert u16(chunks[index+1], 0) == 0x103
        home = bytearray(c)
        put32(home, a[0x010100d0]+16, HOME_ID)
        # Home -> Search -> TV -> ...; retain the native layout, focus background
        # and packed-chain placement. No overlay or independent position.
        put32(home, a[0x7f04039b]+16, SEARCH_ID)  # bottomToTop
        top = a[0x7f0403b8]  # search topToTop becomes topToBottom(Home)
        put32(c, top+4, ids.index(0x7f0403b7))
        c[top+15] = 1
        put32(c, top+16, HOME_ID)
        chunks[index:index] = [home, bytearray(chunks[index+1])]
        result = b"".join(chunks)
        return struct.pack("<HHI", 3, 8, len(result)+8) + result
    raise ValueError("Pinned native Search menu row not found")
