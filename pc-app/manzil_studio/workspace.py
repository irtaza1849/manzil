"""Makes sure Studio has a full content folder to work in, on any PC.

On the owner's development PC the Git project folder is used as it is. Anywhere else
Studio keeps its own copy in %APPDATA%\\ManzilStudio\\workspace\\content and, the first time:
  1. downloads the published content from GitHub (every file checked against the manifest), so
     Studio continues from what phones already have; or, if offline,
  2. copies the starter content bundled inside the installer.
"""
from __future__ import annotations

import hashlib
import json
import shutil
import sys
from pathlib import Path

import httpx

from .config import REPO_SLUG, Settings

RAW = f"https://raw.githubusercontent.com/{REPO_SLUG}/main/content/v3/"


def bundled_starter() -> Path | None:
    """content/v3 packed into the program by PyInstaller (or the repo copy when run from source)."""
    roots = [Path(getattr(sys, "_MEIPASS", "")) / "manzil_studio" / "starter" / "v3",
             Path(__file__).with_name("starter") / "v3",
             Path(__file__).resolve().parents[2] / "content" / "v3"]
    return next((r for r in roots if (r / "catalog.json").is_file()), None)


def download(v3: Path, get=None) -> int:
    """Download the published content into v3 (via a temporary folder). Returns the content version."""
    get = get or (lambda url: httpx.get(url, timeout=60, follow_redirects=True).raise_for_status().content)
    manifest = get(RAW + "manifest.json")
    m = json.loads(manifest)
    stage = v3.with_name("v3-download")
    shutil.rmtree(stage, ignore_errors=True)
    for f in m["files"]:
        p = Path(f["path"])
        if p.is_absolute() or ".." in p.parts:
            raise ValueError(f"Unsafe path in manifest: {f['path']}")
        data = get(RAW + f["path"])
        if len(data) != f["size"] or hashlib.sha256(data).hexdigest() != f["sha256"]:
            raise ValueError(f"{f['path']} did not match the manifest")
        out = stage / p
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_bytes(data)
    (stage / "manifest.json").write_bytes(manifest)
    if v3.exists():
        shutil.rmtree(v3)
    stage.rename(v3)
    return m["version"]


def ensure_vocab(settings: Settings, log=lambda m: None, get=None) -> None:
    """content/vocab.json (the word list for the word game) sits next to v3, so fetch it too."""
    f = settings.content_dir / "vocab.json"
    if f.is_file():
        return
    f.parent.mkdir(parents=True, exist_ok=True)
    get = get or (lambda url: httpx.get(url, timeout=60, follow_redirects=True).raise_for_status().content)
    try:
        data = get(RAW.replace("content/v3/", "content/") + "vocab.json")
        json.loads(data)
        f.write_bytes(data)
        return
    except Exception:  # noqa: BLE001 - offline: use the copy inside the program
        pass
    starter = bundled_starter()
    if starter and (starter.parent / "vocab.json").is_file():
        shutil.copy(starter.parent / "vocab.json", f)
    else:
        log("The word list (vocab.json) is missing; the word game will use lesson words only.")


def ensure(settings: Settings, log=lambda m: None, get=None) -> None:
    if settings.uses_project:          # the owner's Git folder is the source; nothing to fetch
        return
    ensure_vocab(settings, log, get)
    v3 = settings.content_dir / "v3"
    if (v3 / "catalog.json").is_file():
        return
    v3.parent.mkdir(parents=True, exist_ok=True)
    try:
        ver = download(v3, get)
        log(f"Copied the published content (version {ver}) from GitHub to start from.")
        return
    except Exception as e:  # noqa: BLE001 - offline or GitHub down: use the starter copy
        log(f"Could not download the published content ({e.__class__.__name__}); using the starter content.")
        shutil.rmtree(v3.with_name("v3-download"), ignore_errors=True)
    starter = bundled_starter()
    if starter:
        shutil.copytree(starter, v3, dirs_exist_ok=True)
