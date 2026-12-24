#!/usr/bin/env python3
"""Package each plugin under plugins/ as an installable zip (manifest.json at the zip root; skills/scripts/docs carried in as-is)."""
import json
import os
import re
import sys
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
DIST = os.path.join(ROOT, "dist")

# Not part of an install package: Python bytecode caches and the records Finder leaves in directories.
SKIP_DIRS = ("__pycache__",)
SKIP_FILES = (".DS_Store",)


def entry_name(rel: str) -> str:
    """Turn a relative path into a zip entry name, always with `/`.

    On Windows os.path.relpath returns backslashes, and the app's installer treats any
    entry containing a backslash (or colon) as an unsafe path and rejects the whole
    package (PluginInstaller.checkName), so swap them before writing the zip.
    """
    return rel.replace("\\", "/")


def plugin_entries(src: str):
    """Yield (zip entry name, disk path) one by one; __pycache__, .pyc and .DS_Store never go in."""
    for dirpath, dirnames, filenames in os.walk(src):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for fn in sorted(filenames):
            if fn.endswith(".pyc") or fn in SKIP_FILES:
                continue
            full = os.path.join(dirpath, fn)
            yield entry_name(os.path.relpath(full, src)), full


# The two manifest fields that decide the artifact file name. Without them no package can
# be built, so a missing one must say clearly which one it is.
REQUIRED_KEYS = ("id", "version")

# These two fields are pasted straight into the artifact file name, so their shape must be
# enforced before packaging too: the app-side PluginManifest.ID comment says the id "also
# serves as the files/plugins/<id>/ directory name; the regex guarantees it cannot build a
# path", and version must be SemVer. A hand-written manifest saying "com.example/x" or
# "1.0" is rejected by the app (invalid_id / invalid_version), while the packager used to
# build paths from it anyway - producing either a stack trace from outside the error's
# reach or an artifact written outside dist, both harder to debug than a plain sentence.
# The regexes mirror PluginManifest.ID and SemVer.RE.
ID_PATTERN = re.compile(r"^[a-z0-9_]+(\.[a-z0-9_-]+)+$")
VERSION_PATTERN = re.compile(
    r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)"
    r"(?:-((?:0|[1-9]\d*|\d*[A-Za-z-][0-9A-Za-z-]*)(?:\.(?:0|[1-9]\d*|\d*[A-Za-z-][0-9A-Za-z-]*))*))?"
    r"(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$"
)


def read_manifest(p: str, src: str) -> dict:
    """Read a plugin manifest; if it cannot be read, stop and say which plugin and why,
    instead of throwing a Python stack trace.

    manifest.json is hand-written JSON: trailing commas, a missing field or an object
    written as an array are all expected inputs; the app-side PluginManifest rejects the
    same manifests fail-closed. So report in plain words here and do not dump the
    json.decoder / KeyError stack on the packager.
    """
    path = os.path.join(src, "manifest.json")
    try:
        with open(path, encoding="utf-8") as f:
            m = json.load(f)
    except (OSError, ValueError) as e:  # json.JSONDecodeError is a subclass of ValueError
        raise SystemExit(f"{p}: manifest.json cannot be read: {e}")
    if not isinstance(m, dict):
        raise SystemExit(f"{p}: manifest.json must be a JSON object, got {type(m).__name__}")
    missing = [k for k in REQUIRED_KEYS if not m.get(k)]
    if missing:
        raise SystemExit(f"{p}: manifest.json is missing {', '.join(missing)}")
    for key, pattern in (("id", ID_PATTERN), ("version", VERSION_PATTERN)):
        value = m[key]
        if not isinstance(value, str):
            raise SystemExit(
                f"{p}: manifest.json {key} must be a string, got {type(value).__name__}")
        if not pattern.match(value):
            raise SystemExit(f"{p}: manifest.json {key} {value!r} is not a valid {key}")
    return m


def build() -> int:
    os.makedirs(DIST, exist_ok=True)
    plugins = [d for d in os.listdir(ROOT)
               if os.path.isdir(os.path.join(ROOT, d)) and not d.startswith(".") and d not in ("dist", "examples")]
    # ids are globally unique: the app installs every plugin into files/plugins/<id>/, and a
    # second install with the same id overwrites the first. So two directories declaring
    # the same id is a manifest problem - and with different versions the artifact file
    # names differ, so the packager used to build two zips in silence and nobody could tell
    # it was a conflict. Catch it up front and report it clearly.
    seen = {}
    for p in sorted(plugins):
        manifest_path = os.path.join(ROOT, p, "manifest.json")
        if not os.path.isfile(manifest_path):
            print(f"skip {p}: no manifest.json", file=sys.stderr)
            continue
        m = read_manifest(p, os.path.join(ROOT, p))
        if m["id"] in seen:
            raise SystemExit(
                f"{p}: manifest.json id {m['id']} is already used by {seen[m['id']]}; "
                f"one id installs over the other in the app, so the two plugins must not share it")
        seen[m["id"]] = p
        out = os.path.join(DIST, f"{m['id']}-{m['version']}.zip")
        with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zf:
            for arcname, full in plugin_entries(os.path.join(ROOT, p)):
                zf.write(full, arcname)
        print(f"built {os.path.relpath(out, ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(build())
