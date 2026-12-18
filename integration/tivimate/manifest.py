"""Edit identity fields in compiled Android XML without rebuilding player resources."""
import struct

OLD = "ar.tvplayer.tv"
PACKAGE = "com.arvio.tv.beta"
# Native APK discovery expects a 14-character process name contained in its path.
# Keep install identity independent from this legacy native-loader constraint.
NATIVE_PROCESS = "com.arvio.tv.b"
assert len(NATIVE_PROCESS) == 14 and PACKAGE.startswith(NATIVE_PROCESS)
IDENTITIES = {
    OLD: PACKAGE,
    **{OLD + suffix: PACKAGE + suffix for suffix in (
        ".fileprovider", ".androidx-startup", ".tivimatevpn.init",
        ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION", ".reminders", ".settings",
        ".action.REMINDER",
    )},
}
NONE = 0xFFFFFFFF


def u16(data, offset):
    return struct.unpack_from("<H", data, offset)[0]


def u32(data, offset):
    return struct.unpack_from("<I", data, offset)[0]


def put32(data, offset, value):
    struct.pack_into("<I", data, offset, value)


class StringPool:
    def __init__(self, chunk):
        count, styles, flags, start, style_start = struct.unpack_from("<5I", chunk, 8)
        if styles:
            raise ValueError("Manifest string styles are not supported")
        self.strings = []
        self.utf8 = bool(flags & 0x100)
        for i in range(count):
            pos = start + u32(chunk, u16(chunk, 2) + 4 * i)
            if self.utf8:
                _, pos = self.length(chunk, pos, 1)
                size, pos = self.length(chunk, pos, 1)
                value = chunk[pos:pos + size].decode("utf-8")
            else:
                size, pos = self.length(chunk, pos, 2)
                value = chunk[pos:pos + 2 * size].decode("utf-16le")
            self.strings.append(value)

    @staticmethod
    def length(data, pos, width):
        high = 0x80 if width == 1 else 0x8000
        first = data[pos] if width == 1 else u16(data, pos)
        pos += width
        if first & high:
            second = data[pos] if width == 1 else u16(data, pos)
            return ((first & ~high) << (8 * width)) | second, pos + width
        return first, pos

    def index(self, value):
        if value not in self.strings:
            self.strings.append(value)
        return self.strings.index(value)

    def encode(self):
        # UTF-16 avoids ambiguous byte/character lengths. Existing indices stay stable.
        offsets, content = [], bytearray()
        for value in self.strings:
            offsets.append(len(content))
            raw = value.encode("utf-16le")
            size = len(raw) // 2
            if size >= 0x8000:
                content.extend(struct.pack("<HH", 0x8000 | (size >> 16), size & 0xFFFF))
            else:
                content.extend(struct.pack("<H", size))
            content.extend(raw + b"\0\0")
        content.extend(b"\0" * (-len(content) % 4))
        start = 28 + len(offsets) * 4
        return (struct.pack("<HH6I", 1, 28, start + len(content), len(offsets), 0, 0, start, 0)
                + struct.pack("<" + "I" * len(offsets), *offsets) + content)


def rewrite_manifest(data, version_code, version_name, native_process=None, source_package=OLD):
    assert u16(data, 0) == 3 and u32(data, 4) == len(data)
    chunks = []
    offset = u16(data, 2)
    pool = None
    while offset < len(data):
        size = u32(data, offset + 4)
        if size < 8 or offset + size > len(data):
            raise ValueError("Invalid XML chunk")
        chunk = bytearray(data[offset:offset + size])
        if u16(chunk, 0) == 1:
            pool = StringPool(chunk)
        chunks.append(chunk)
        offset += size
    if pool is None:
        raise ValueError("Missing string pool")
    resource_map = next(c for c in chunks if u16(c, 0) == 0x180)
    resource_ids = list(struct.unpack_from("<" + "I" * ((len(resource_map) - 8) // 4), resource_map, 8))
    changed = set()
    for chunk in chunks:
        if u16(chunk, 0) != 0x102:
            continue
        tag = pool.strings[u32(chunk, 20)]
        start = 16 + u16(chunk, 24)
        stride, count = u16(chunk, 26), u16(chunk, 28)
        for i in range(count):
            pos = start + stride * i
            attr = pool.strings[u32(chunk, pos + 4)]
            kind, value = chunk[pos + 15], u32(chunk, pos + 16)
            text = pool.strings[value] if kind == 3 else None
            replacement = None
            number = None
            if tag == "manifest" and attr == "package":
                assert source_package in (OLD, PACKAGE) and text == source_package
                replacement = PACKAGE
            elif tag == "manifest" and attr == "versionCode":
                number = version_code
            elif tag == "manifest" and attr == "versionName":
                replacement = version_name
            elif tag == "uses-sdk" and attr == "minSdkVersion":
                number = 26
            elif tag == "application" and attr == "label":
                replacement = "Extreme Hub"
            elif attr in ("name", "targetActivity", "backupAgent", "appComponentFactory") and text:
                if text.startswith("."):
                    replacement = OLD + text
                elif text in IDENTITIES:
                    replacement = IDENTITIES[text]
            elif attr in ("authorities", "taskAffinity") and text in IDENTITIES:
                replacement = IDENTITIES[text]
            if replacement is not None:
                index = pool.index(replacement)
                put32(chunk, pos + 8, index)
                chunk[pos + 15] = 3
                put32(chunk, pos + 16, index)
                changed.add((tag, attr))
            elif number is not None:
                put32(chunk, pos + 8, NONE)
                chunk[pos + 15] = 0x10
                put32(chunk, pos + 16, number)
                changed.add((tag, attr))
        if tag == "application" and native_process is not None:
            assert all(pool.strings[u32(chunk, start + stride * i + 4)] != "process"
                       for i in range(count)), "Application already declares a process"
            # Preserve Android's resource-ID attribute order for obtainAttributes.
            name_index = pool.index("process")
            assert resource_ids[name_index] == 0x01010011
            namespace = pool.index("http://schemas.android.com/apk/res/android")
            value = pool.index(native_process)
            attribute = struct.pack("<IIIHBBI", namespace, name_index, value, 8, 0, 3, value)
            index = count
            for i in range(count):
                attribute_name = u32(chunk, start + stride * i + 4)
                if resource_ids[attribute_name] > 0x01010011:
                    index = i
                    break
            chunk[start + stride * index:start + stride * index] = attribute
            struct.pack_into("<H", chunk, 28, count + 1)
            for field in (30, 32, 34):
                old = u16(chunk, field)
                if old and old >= index + 1:
                    struct.pack_into("<H", chunk, field, old + 1)
            put32(chunk, 4, len(chunk))
    required = {("manifest", "package"), ("manifest", "versionCode"), ("manifest", "versionName")}
    if source_package == OLD:
        required.add(("application", "name"))
    assert required <= changed
    # Keep the old updater callback component resolvable across replacement,
    # and expose a host-classloader activity for future embedded installations.
    def element(tag, attributes, children=b""):
        ns = pool.index("http://schemas.android.com/apk/res/android")
        attrs = []
        for name, value in attributes.items():
            index = pool.index(name)
            if index >= len(resource_ids):
                resource_ids.extend([0] * (index + 1 - len(resource_ids)))
                resource_ids[index] = {"targetActivity": 0x01010202}[name]
            kind = 0x12 if isinstance(value, bool) else 3
            data = int(value) if isinstance(value, bool) else pool.index(value)
            attrs.append((resource_ids[index], struct.pack("<IIIHBBI", ns, index,
                NONE if kind != 3 else data, 8, 0, kind, data)))
        attrs.sort(key=lambda a: a[0])
        start = struct.pack("<HHIIIIIHHHHHH", 0x102, 16, 36+20*len(attrs),
            0, NONE, NONE, pool.index(tag), 20, 20, len(attrs), 0, 0, 0)
        end = struct.pack("<HHIIIII", 0x103, 16, 24, 0, NONE, NONE, pool.index(tag))
        return start + b"".join(a[1] for a in attrs) + children + end
    components = element("activity", {
        "name": "com.arvio.mergeproof.UpdateInstallActivity", "exported": False,
    }) + element("activity-alias", {
        "name": "com.arflix.tv.updater.UpdateInstallActivity",
        "targetActivity": "com.arvio.mergeproof.UpdateInstallActivity", "exported": False,
    }) + element("receiver", {
        "name": "com.arvio.mergeproof.UpdateReplacedReceiver", "exported": False,
    }, element("intent-filter", {}, element("action", {
        "name": "android.intent.action.MY_PACKAGE_REPLACED",
    })))
    for i, chunk in enumerate(chunks):
        if u16(chunk, 0) == 0x103 and pool.strings[u32(chunk, 20)] == "application":
            chunks.insert(i, components)
            break
    resource_map[:] = struct.pack("<HHI", 0x180, 8, 8+4*len(resource_ids)) + \
        struct.pack("<" + "I"*len(resource_ids), *resource_ids)
    result = b"".join(pool.encode() if u16(c, 0) == 1 else c for c in chunks)
    return struct.pack("<HHI", 3, 8, 8 + len(result)) + result


def rewrite_resource_package(data):
    # Resource IDs and all resource contents stay unchanged. Only the package's
    # fixed-width name changes to match Context.getPackageName()/getIdentifier.
    result = bytearray(data)
    assert u16(result, 0) == 2
    offset, found = u16(result, 2), False
    while offset < len(result):
        size = u32(result, offset + 4)
        assert size >= 8
        if u16(result, offset) == 0x200:
            pos = offset + 12
            name = bytes(result[pos:pos + 256]).decode("utf-16le").rstrip("\0")
            if name == OLD:
                result[pos:pos + 256] = PACKAGE.encode("utf-16le").ljust(256, b"\0")
                found = True
        offset += size
    assert found, "Player resource package not found"
    return bytes(result)
