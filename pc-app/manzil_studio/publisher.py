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


PENDING = "pending-upload.json"


def _pending_file() -> Path:
    from .config import home_dir
    return home_dir() / PENDING


def _load_pending() -> dict:
    f = _pending_file()
    try:
        return json.loads(f.read_text("utf-8")) if f.is_file() else {"changed": [], "removed": []}
    except ValueError:
        return {"changed": [], "removed": []}


def _save_pending(p: dict) -> None:
    f = _pending_file()
    if not p["changed"] and not p["removed"]:
        f.unlink(missing_ok=True)
        return
    tmp = f.with_suffix(".tmp")
    tmp.write_text(json.dumps(p), "utf-8")
    tmp.replace(f)


def publish(settings: Settings, log=lambda m: None, push: bool = True, gh_factory=None) -> str:
    """Upload new content. On the owner's PC (Git project folder) this uses Git; on any other PC
    it uses the GitHub token over HTTPS. Files waiting for upload are remembered on disk, so a
    failed or offline upload is retried later instead of being forgotten."""
    v3 = settings.content_dir / "v3"
    m, changed = build_manifest(v3)
    pending = _load_pending()
    if changed:
        pending["changed"] = sorted(set(pending["changed"]) | set(m["changed"]) | {"manifest.json"})
        pending["removed"] = sorted((set(pending["removed"]) | set(m["removed"])) - set(pending["changed"]))
        _save_pending(pending)
    if not pending["changed"] and not pending["removed"]:
        return "Nothing new to publish."
    msg = f"Content version {m['version']}: {len(pending['changed'])} files changed"
    git = git_path() if settings.uses_project else None
    if git:
        repo = settings.repo
        code, out = run([git, "add", "content"], cwd=repo)
        if code != 0:
            raise RuntimeError(out)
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
    else:
        from . import github
        if not push:
            return f"Content version {m['version']} saved on this PC."
        if gh_factory is None and not github.has():
            return (f"Content version {m['version']} saved on this PC. Connect GitHub in Key and settings "
                    "to send it to phones.")
        gh = gh_factory() if gh_factory else github.GitHub()
        files = {f"content/v3/{p}": (v3 / p).read_bytes() for p in pending["changed"] if (v3 / p).is_file()}
        gh.publish(files, [f"content/v3/{p}" for p in pending["removed"]], msg)
    _save_pending({"changed": [], "removed": []})
    return f"Published content version {m['version']} ({len(pending['changed'])} files changed)."
