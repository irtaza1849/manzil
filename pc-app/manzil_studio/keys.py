"""The Gemini key: paste once on the PC, never in any build or file.

- Saved in Windows Credential Manager (keyring), protected by the Windows login.
- Copied to the GitHub secret GEMINI_API_KEY for the news job (through stdin).
- Shown to the phone only as a QR code, only when asked, on this PC's screen.
"""
from __future__ import annotations

import io
import re

import keyring
from keyring.errors import PasswordDeleteError

from .config import REPO_SLUG, gh_path, run

SERVICE = "ManzilStudio"
USER = "gemini-api-key"
QR_PREFIX = "MANZILKEY1:"


def clean(key: str) -> str:
    key = (key or "").strip().strip('"').strip("'")
    if not re.fullmatch(r"[A-Za-z0-9_.\-]{20,200}", key):
        raise ValueError("That does not look like a Gemini key. Copy it again from aistudio.google.com/apikey.")
    return key


MAX_KEYS = 6


def _slot(n: int) -> str:
    return USER if n == 0 else f"{USER}-{n + 1}"      # key 1 keeps its old name, so old installs still work


def all_keys() -> list[str]:
    out = []
    for n in range(MAX_KEYS):
        k = keyring.get_password(SERVICE, _slot(n))
        if k and k not in out:
            out.append(k)
    return out


def _write(keys: list[str]) -> None:
    for n in range(MAX_KEYS):
        if n < len(keys):
            keyring.set_password(SERVICE, _slot(n), keys[n])
        else:
            try:
                keyring.delete_password(SERVICE, _slot(n))
            except PasswordDeleteError:
                pass


def get() -> str:
    """Key 1. With two or more keys it is kept for the phone only (see phone_key)."""
    ks = all_keys()
    return ks[0] if ks else ""


def phone_key() -> str:
    """The key the phone gets by QR. With 2+ keys, Studio and the news job never use it."""
    return get()


def work_keys() -> list[str]:
    """Keys Studio's own work may use: all but the phone key, or the only key if there is one."""
    ks = all_keys()
    return ks[1:] if len(ks) > 1 else ks


def news_key() -> str:
    """The key sent to GitHub for the daily news job: a Studio key, never the phone's when there are 2+."""
    ks = work_keys()
    return ks[0] if ks else ""


def has() -> bool:
    return bool(all_keys())


def hints() -> list[str]:
    return [f"•••• {k[-4:]}" for k in all_keys()]


def hint() -> str:
    h = hints()
    if not h:
        return "No key yet"
    return h[0] + (f" + {len(h) - 1} more" if len(h) > 1 else "")


def save(key: str) -> None:
    """Replaces the first key (kept for older code and tests)."""
    ks = all_keys()
    k = clean(key)
    _write([k] + [x for x in ks[1:] if x != k])


def add(key: str) -> int:
    """Adds a key at the end. Returns how many keys there are now."""
    k = clean(key)
    ks = all_keys()
    if k in ks:
        raise ValueError("That key is already saved.")
    if len(ks) >= MAX_KEYS:
        raise ValueError(f"Up to {MAX_KEYS} keys can be saved. Remove one first.")
    _write(ks + [k])
    return len(ks) + 1


def remove(index: int) -> None:
    ks = all_keys()
    if not 0 <= index < len(ks):
        raise ValueError("No such key.")
    _write(ks[:index] + ks[index + 1:])


def forget() -> None:
    _write([])


def push_to_github(key: str | None = None) -> str:
    """Updates the repository secret used by the daily news job (GitHub token, else GitHub CLI)."""
    k = key or news_key()
    if not k:
        raise RuntimeError("No key saved yet.")
    from . import github
    if github.has():
        return github.GitHub().set_secret("GEMINI_API_KEY", k)
    gh = gh_path()
    if not gh:
        raise RuntimeError("Connect GitHub (below) so the news job can use the key too.")
    code, out = run([gh, "secret", "set", "GEMINI_API_KEY", "--repo", REPO_SLUG], stdin=k)
    if code != 0:
        raise RuntimeError(out or "GitHub refused the secret.")
    return "GitHub secret updated."


def push_model_to_github(model: str) -> str:
    from . import github
    if github.has():
        return github.GitHub().set_variable("GEMINI_MODEL", model)
    gh = gh_path()
    if not gh:
        raise RuntimeError("Connect GitHub so the news job uses the same model.")
    code, out = run([gh, "variable", "set", "GEMINI_MODEL", "--repo", REPO_SLUG, "--body", model])
    if code != 0:
        raise RuntimeError(out or "GitHub refused the variable.")
    return "GitHub model setting updated."


def start_news() -> str:
    from . import github
    if github.has():
        return github.GitHub().run_workflow("news.yml")
    gh = gh_path()
    if not gh:
        raise RuntimeError("Connect GitHub in Key and settings first.")
    code, out = run([gh, "workflow", "run", "news.yml", "--repo", REPO_SLUG])
    if code != 0:
        raise RuntimeError(out or "GitHub did not start the job.")
    return "News job started on GitHub. Phones get it in a few minutes."


def qr_payload(model: str) -> str:
    k = phone_key()
    if not k:
        raise RuntimeError("No key saved yet.")
    return f"{QR_PREFIX}{k}|{model}"


def qr_png(model: str) -> bytes:
    import qrcode
    img = qrcode.make(qr_payload(model), border=3, box_size=8,
                      error_correction=qrcode.constants.ERROR_CORRECT_M)
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    return buf.getvalue()


# ---------------------------------------------------------------- the same keys on every PC
SYNC_VAR = "MANZIL_STUDIO_KEYS"   # a repository variable: readable only with access to the repo, not public


def _remote(gh) -> dict | None:
    import json
    raw = gh.get_variable(SYNC_VAR)
    if not raw:
        return None
    try:
        d = json.loads(raw)
        return d if isinstance(d.get("keys"), list) else None
    except (ValueError, AttributeError):
        return None


def sync_push(settings, gh=None) -> str:
    """After a change on this PC: this PC's key list becomes the list for every PC."""
    import json
    import time
    from . import github
    if gh is None:
        if not github.has():
            return ""
        gh = github.GitHub()
    stamp = time.time()
    gh.set_variable(SYNC_VAR, json.dumps({"keys": all_keys(), "updated": stamp}))
    settings.keys_synced = stamp
    settings.save()
    return "Keys synced to your other PCs."


def sync_pull(settings, gh=None) -> str:
    """Take newer keys from GitHub; if GitHub has none yet, give it this PC's keys."""
    from . import github
    if gh is None:
        if not github.has():
            return ""
        gh = github.GitHub()
    remote = _remote(gh)
    if remote is None:
        return sync_push(settings, gh) if all_keys() else ""
    ks = [clean(k) for k in remote["keys"] if isinstance(k, str)][:MAX_KEYS]
    if not settings.keys_synced:                 # this PC's first sync: keep its keys too (merge)
        local = all_keys()
        merged = (ks + [k for k in local if k not in ks])[:MAX_KEYS]
        _write(merged)
        if merged != ks:
            sync_push(settings, gh)
            return f"Keys merged with your other PCs ({len(merged)} keys)."
        settings.keys_synced = float(remote.get("updated", 0))
        settings.save()
        return "Keys updated from your other PC." if merged != local else ""
    if float(remote.get("updated", 0)) <= settings.keys_synced:
        return ""
    changed = ks != all_keys()
    _write(ks)
    settings.keys_synced = float(remote["updated"])
    settings.save()
    return f"Keys updated from your other PC ({len(ks)} key{'s' if len(ks) != 1 else ''})." if changed else ""
