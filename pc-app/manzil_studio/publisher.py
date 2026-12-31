"""Builds content/v3/manifest.json and publishes to GitHub.

The manifest lists every file with its SHA-256 and size, plus what changed and
what was removed since the last version. Phones download only changed files,
check each hash, and switch to the new version in one step (see the app's
ContentSync), so a broken download never replaces good content.
"""
from __future__ import annotations

import datetime as dt
import hashlib
import json
from pathlib import Path

from .config import Settings, git_path, run
from .schemas import Manifest

MIN_APP_VERSION = 3          # phones older than versionCode 3 keep using the 1.0 index
SKIP_SUFFIXES = (".tmp",)


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1 << 16), b""):
            h.update(block)
    return h.hexdigest()


def build_manifest(v3: Path, now: str | None = None) -> tuple[dict, bool]:
    """Returns (manifest, changed?). Version rises only when a file changed."""
    old = {}
    old_version = 0
    mf = v3 / "manifest.json"
    if mf.is_file():
        prev = json.loads(mf.read_text("utf-8"))
        old = {f["path"]: f["sha256"] for f in prev.get("files", [])}
        old_version = prev.get("version", 0)
    files = []
    for p in sorted(v3.rglob("*")):
        if not p.is_file() or p.name == "manifest.json" or p.suffix in SKIP_SUFFIXES:
            continue
        rel = p.relative_to(v3).as_posix()
        files.append({"path": rel, "sha256": sha256(p), "size": p.stat().st_size})
    new = {f["path"]: f["sha256"] for f in files}
    changed = sorted(p for p, h in new.items() if old.get(p) != h)
    removed = sorted(p for p in old if p not in new)
    if old_version and not changed and not removed:
        return json.loads(mf.read_text("utf-8")), False
    m = Manifest.model_validate({"schema": 3, "version": old_version + 1, "minAppVersion": MIN_APP_VERSION,
                                 "created": now or dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
                                 "files": files, "changed": changed, "removed": removed})
    data = m.model_dump(by_alias=True)
    tmp = mf.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=0), "utf-8", newline="\n")
    tmp.replace(mf)
    return data, True


def publish(settings: Settings, log=lambda m: None, push: bool = True) -> str:
    v3 = settings.content_dir / "v3"
    m, changed = build_manifest(v3)
    if not changed:
        return "Nothing new to publish."
    git = git_path()
    if not git:
        return f"Content version {m['version']} saved on this PC. Git was not found, so it was not uploaded."
    repo = settings.repo
    code, out = run([git, "add", "content"], cwd=repo)
    if code != 0:
        raise RuntimeError(out)
    msg = f"Content version {m['version']}: {len(m['changed'])} files changed"
    code, out = run([git, "commit", "-m", msg, "--", "content"], cwd=repo)
    if code != 0 and "nothing to commit" not in out:
        raise RuntimeError(out)
    if push:
        code, out = run([git, "pull", "--rebase", "--autostash"], cwd=repo, timeout=300)
        if code != 0:
            log("Pull before upload failed: " + out[:300])
        code, out = run([git, "push"], cwd=repo, timeout=300)
        if code != 0:
            raise RuntimeError("Saved on this PC, but upload failed: " + out[:400])
    return f"Published content version {m['version']} ({len(m['changed'])} files changed)."
