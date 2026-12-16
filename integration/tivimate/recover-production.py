"""Recovery packaging only: retain published APK code/resources byte-for-byte."""
import hashlib
import re
import sys
import zipfile
from pathlib import Path
from manifest import StringPool, u16, u32, put32

SOURCE_SHA = "6772c4ae803a8a74de394ca548de0ce239cecf9c553b20fbdfc9bd4ce66dc267"
SIGNATURE = r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)"


def recovery_manifest(data):
    result = bytearray(data)
    pos, pool, patched = u16(data, 2), None, 0
    while pos < len(data):
        size = u32(data, pos + 4)
        assert size >= 8
        if u16(data, pos) == 1:
            pool = StringPool(data[pos:pos + size])
        elif u16(data, pos) == 0x102 and pool.strings[u32(data, pos + 20)] == "manifest":
            start = pos + 16 + u16(data, pos + 24)
            stride, count = u16(data, pos + 26), u16(data, pos + 28)
            for i in range(count):
                attr = start + stride * i
                if pool.strings[u32(data, attr + 4)] == "versionCode":
                    assert data[attr + 15] == 0x10 and u32(data, attr + 16) == 453
                    assert u32(data, attr + 8) == 0xFFFFFFFF
                    # Same version as the failed production-identity test:
                    # Android permits equal-code, same-certificate replacement.
                    put32(result, attr + 16, 454)
                    patched += 1
        pos += size
    assert patched == 1
    return bytes(result)


mode, source_path, target_path = sys.argv[1:4]
source, target = Path(source_path), Path(target_path)
assert hashlib.sha256(source.read_bytes()).hexdigest() == SOURCE_SHA, "Unexpected production source"
with zipfile.ZipFile(source) as old:
    names = {n for n in old.namelist() if not re.fullmatch(SIGNATURE, n, re.I)}
    if mode == "package":
        with zipfile.ZipFile(target, "w") as new:
            for info in old.infolist():
                if info.filename not in names:
                    continue
                data = old.read(info)
                if info.filename == "AndroidManifest.xml":
                    data = recovery_manifest(data)
                new.writestr(info, data)
    elif mode == "verify":
        with zipfile.ZipFile(target) as new:
            assert new.testzip() is None
            assert names == {n for n in new.namelist() if not re.fullmatch(SIGNATURE, n, re.I)}
            for name in names:
                expected = old.read(name)
                if name == "AndroidManifest.xml":
                    expected = recovery_manifest(expected)
                assert new.read(name) == expected, "Unexpected change: " + name
        print("PASS: every code/resource/asset payload matches published 2.0.137 exactly")
        print("PASS: manifest changed only versionCode 453 -> 454; no integration code included")
        print("SHA-256:", hashlib.sha256(target.read_bytes()).hexdigest())
    else:
        raise ValueError("Unknown mode")
