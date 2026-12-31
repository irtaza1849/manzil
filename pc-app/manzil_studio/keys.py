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


def get() -> str:
    return keyring.get_password(SERVICE, USER) or ""


def has() -> bool:
    return bool(get())


def hint() -> str:
    k = get()
    return f"•••• {k[-4:]}" if k else "No key yet"


def save(key: str) -> None:
    keyring.set_password(SERVICE, USER, clean(key))


def forget() -> None:
    try:
        keyring.delete_password(SERVICE, USER)
    except PasswordDeleteError:
        pass


def push_to_github(key: str | None = None) -> str:
    """Updates the repository secret used by the daily news job (GitHub token, else GitHub CLI)."""
    k = key or get()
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
    k = get()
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
