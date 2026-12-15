"""Operator-only local signing; never put the real ID, signing key or ticket in CI/Git."""
import argparse
import base64
import datetime as dt
import hashlib
import json
from pathlib import Path
import re
import subprocess

p = argparse.ArgumentParser()
p.add_argument("--signing-key", type=Path, required=True, help="Private P-256 key outside the source tree")
p.add_argument("--registration-file", type=Path, required=True, help="Approved single-ID file outside the source tree")
p.add_argument("--attribution", type=Path, required=True, help="Official unmodified PNG")
p.add_argument("--out", type=Path, required=True, help="Private destination for registration.signed")
p.add_argument("--hours", type=int, default=48, choices=range(1, 169), metavar="1..168")
p.add_argument("--sdk-approved", action="store_true", help="Streaming trial confirmed permitted for this app")
p.add_argument("--private-use-cleared", action="store_true", required=True,
               help="Confirmed exact registration, identity, branding, use and allowlist before signing")
a = p.parse_args()
repo = Path(__file__).resolve().parents[2]
for f in (a.signing_key, a.registration_file, a.out):
    if f.resolve().is_relative_to(repo):
        p.error("Keep the signing key, registration file and signed ticket outside the source tree.")
app = a.registration_file.read_text(encoding="ascii").strip()
if not re.fullmatch(r"[A-Za-z0-9]{1,128}", app):
    p.error("The private registration file is not a valid single identifier.")
mark = a.attribution.read_bytes()
if not (mark.startswith(b"\x89PNG\r\n\x1a\n") and len(mark) <= 1048576):
    p.error("Use the approved unmodified Spotify attribution PNG.")
expiry = dt.datetime.now(dt.timezone.utc) + dt.timedelta(hours=a.hours)
payload = json.dumps({
    "purpose": "spotless-windows-personal-sdk-trial-v1", "tier": "personal",
    "clientId": app, "playlistAccess": True, "sdkTrial": a.sdk_approved,
    "expires": expiry.isoformat(), "attributionSha256": hashlib.sha256(mark).hexdigest()
}, separators=(",", ":")).encode()
signature = subprocess.run(["openssl", "dgst", "-sha256", "-sign", str(a.signing_key)],
                           input=payload, check=True, capture_output=True).stdout
encoded = {name: base64.b64encode(raw).decode("ascii")
           for name, raw in (("payload", payload), ("signature", signature))}
# Refuse overwriting an older ticket and preserve private permissions on this host.
with open(a.out, "x", encoding="ascii", opener=lambda path, flags: __import__("os").open(path, flags, 0o600)) as file:
    json.dump(encoded, file, separators=(",", ":"))
