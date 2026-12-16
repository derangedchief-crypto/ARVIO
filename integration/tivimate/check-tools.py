import hashlib
import sys
from pathlib import Path

root = Path(sys.argv[1])
for name, expected in {
    "dexlib.jar": "5a5c8982d8bd7d6e3bb1a0713049e3c78b719ec32b20f6b619885cec30a0dd61",
    "guava.jar": "686404f2d1d4d221911f96bd627ff60dac2226a5dfa6fb8ba517073eb97ec0ef",
}.items():
    assert hashlib.sha256((root / name).read_bytes()).hexdigest() == expected, name
print("Pinned packaging dependency checksums passed")
