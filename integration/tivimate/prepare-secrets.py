"""Workflow-only configuration. Never print secret values."""
import os
from pathlib import Path

keys = ("TMDB_API_KEY", "ENTITLEMENT_CLOUD_STREAM_MANIFEST_URL", "SENTRY_DSN",
        "SUPABASE_URL", "SUPABASE_ANON_KEY", "APP_ANON_KEY",
        "TRAKT_CLIENT_ID", "TRAKT_CLIENT_SECRET")
required = keys[:5]
missing = [key for key in required if not os.environ.get(key, "").strip()]
if missing:
    raise SystemExit("Missing GitHub build secrets: " + ", ".join(missing))


def escape(value):
    return (value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
            .replace("\t", "\\t").replace(":", "\\:").replace("=", "\\="))


content = Path("secrets.defaults.properties").read_text() + "\n"
for key in keys:
    value = os.environ.get(key, "")
    if key == "APP_ANON_KEY" and not value:
        value = os.environ["SUPABASE_ANON_KEY"]
    if value:
        content += key + "=" + escape(value) + "\n"
Path("secrets.properties").write_text(content)
print("GitHub production configuration prepared")
