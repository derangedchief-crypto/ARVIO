"""Ensure the secrets plugin actually emitted the supplied CI configuration."""
import json
import os
import re
from pathlib import Path

files = list(Path("app/build/generated").rglob("BuildConfig.java"))
files = [p for p in files if "/sideload/staging/" in p.as_posix()
         or "sideloadStaging" in p.as_posix()]
assert len(files) == 1, "Expected one staging BuildConfig"
text = files[0].read_text()
for key in ("TMDB_API_KEY", "ENTITLEMENT_CLOUD_STREAM_MANIFEST_URL",
            "SUPABASE_URL", "SUPABASE_ANON_KEY", "SENTRY_DSN"):
    match = re.search(r"\b" + key + r'\s*=\s*("(?:[^"\\]|\\.)*")', text)
    assert match and json.loads(match[1]) == os.environ[key], "Build configuration mismatch: " + key
assert 'APPLICATION_ID = "com.arvio.tv.integration"' in text
print("Verified GitHub secrets reached the embedded staging build")
