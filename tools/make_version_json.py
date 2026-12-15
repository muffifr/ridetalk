"""Makes version.json for a release (used by .github/workflows/release.yml; also works by hand).

   python tools/make_version_json.py RideTalk.apk 0.2.0 2 https://github.com/muffifr/ridetalk/releases/download/v0.2.0/RideTalk.apk "What changed"

The app compares version_code with its own and, when it is higher, downloads "apk" and checks "apk_sha256".
"""
import hashlib
import json
import sys

if len(sys.argv) < 5:
    sys.exit(__doc__)
apk, version, code, url = sys.argv[1:5]
notes = sys.argv[5] if len(sys.argv) > 5 else ""
out = {
    "version": version,
    "version_code": int(code),
    "notes": notes,
    "apk": url,
    "apk_sha256": hashlib.sha256(open(apk, "rb").read()).hexdigest(),
}
json.dump(out, open("version.json", "w"), indent=2)
print(f"version.json written for v{version} (code {code})")
