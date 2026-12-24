"""Publish an update to every phone running RideTalk. Needs git and this repo on GitHub.

   python tools/release.py 0.2.0 "What changed"

Sets versionName to 0.2.0 and adds 1 to versionCode in app/build.gradle.kts, commits and pushes to main.
GitHub then builds the signed APK + version.json, tags v0.2.0 and makes a Release; the app offers it
under Updates within a minute or two of the build finishing.
Releases happen only when the user says so, and the version must always go up.
"""
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GRADLE = ROOT / "app" / "build.gradle.kts"


def git(*a):
    return subprocess.run(["git", *a], cwd=ROOT, check=True, text=True, capture_output=True).stdout.strip()


def vt(v):
    return tuple(int(x) for x in re.findall(r"\d+", v))


if __name__ == "__main__":
    if len(sys.argv) < 2 or not re.fullmatch(r"\d+\.\d+\.\d+", sys.argv[1]):
        sys.exit(__doc__)
    if "--no-push" not in sys.argv and git("rev-parse", "--abbrev-ref", "HEAD") != "main":
        sys.exit("Switch to main first: this pushes everything on the current branch to main.")
    new = sys.argv[1]
    notes = sys.argv[2] if len(sys.argv) > 2 and not sys.argv[2].startswith("--") else f"Version {new}"
    g = GRADLE.read_text(encoding="utf-8")
    cur = re.search(r'versionName = "([^"]+)"', g).group(1)
    code = int(re.search(r"versionCode = (\d+)", g).group(1))
    if vt(new) <= vt(cur):
        sys.exit(f"{new} must be higher than the current version {cur}, or the phones will not offer it.")
    g = re.sub(r'versionName = "[^"]+"', f'versionName = "{new}"', g, count=1)
    g = re.sub(r"versionCode = \d+", f"versionCode = {code + 1}", g, count=1)
    GRADLE.write_text(g, encoding="utf-8")
    if "--no-push" in sys.argv:
        print(f"Version set to {new} (code {code + 1}), not committed.")
        sys.exit(0)
    try:
        # naming the file keeps anything else already staged out of the release commit
        git("commit", "-m", f"Release {new}\n\n{notes}", "--", str(GRADLE))
        git("push", "origin", "HEAD:main")
    except subprocess.CalledProcessError as e:
        sys.exit(
            f"git failed: {e.stderr or e.stdout}\n"
            "If the release commit was made and only the push failed, don't run this again: "
            "run `git pull --rebase origin main`, then `git push origin HEAD:main`."
        )
    print(f"Released v{new}. GitHub is building it now (Actions tab); phones will offer it in a few minutes.")
