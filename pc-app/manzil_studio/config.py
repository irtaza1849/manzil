"""Paths, settings and helpers for running other programs."""
from __future__ import annotations

import json
import os
import secrets as _secrets
import shutil
import subprocess
from dataclasses import asdict, dataclass, field
from pathlib import Path

APP_NAME = "Manzil Studio"
APP_VERSION = "2.0.0"
REPO_SLUG = "irtaza1849/manzil"
DEFAULT_MODEL = "gemini-helium"
NO_WINDOW = 0x08000000 if os.name == "nt" else 0   # no console windows flashing


def home_dir() -> Path:
    base = os.environ.get("MANZIL_STUDIO_HOME") or os.path.join(
        os.environ.get("APPDATA") or str(Path.home()), "ManzilStudio")
    p = Path(base)
    p.mkdir(parents=True, exist_ok=True)
    return p


def guess_repo() -> str:
    """The Manzil project folder: next to this package when run from source."""
    here = Path(__file__).resolve()
    for parent in here.parents:
        if (parent / "content").is_dir() and (parent / "settings.gradle.kts").is_file():
            return str(parent)
    for cand in (r"D:\Irtaza\Manzil", str(Path.home() / "Manzil")):
        if Path(cand, "content").is_dir():
            return cand
    return ""


@dataclass
class Settings:
    repo: str = ""
    model: str = DEFAULT_MODEL
    rpm: int = 8                 # requests a minute (kept under the free limit)
    rpd: int = 200               # requests a day
    auto_publish: bool = True
    publish_every_min: int = 30  # gather changes, then publish together
    paused: bool = False
    max_rewrites: int = 2
    lessons_per_day: int = 40    # Studio's own cap on new lessons a day
    port: int = 47615
    token: str = field(default_factory=lambda: _secrets.token_urlsafe(24))

    @staticmethod
    def file() -> Path:
        return home_dir() / "settings.json"

    @classmethod
    def load(cls) -> "Settings":
        s = cls()
        f = cls.file()
        if f.is_file():
            try:
                data = json.loads(f.read_text("utf-8"))
                for k, v in data.items():
                    if hasattr(s, k):
                        setattr(s, k, v)
            except (ValueError, OSError):
                pass
        if not s.repo:
            s.repo = guess_repo()
        s.save()
        return s

    def save(self) -> None:
        tmp = self.file().with_suffix(".tmp")
        tmp.write_text(json.dumps(asdict(self), indent=2), "utf-8")
        os.replace(tmp, self.file())

    @property
    def content_dir(self) -> Path:
        return Path(self.repo) / "content"


# ---------------------------------------------------------------- programs
def find_tool(name: str, extra: list[str]) -> str | None:
    found = shutil.which(name)
    if found:
        return found
    return next((p for p in extra if Path(p).is_file()), None)


def git_path() -> str | None:
    return find_tool("git", [r"E:\Irtaza\tools\Git\cmd\git.exe", r"C:\Program Files\Git\cmd\git.exe"])


def gh_path() -> str | None:
    return find_tool("gh", [r"D:\Irtaza\softwares\gh\bin\gh.exe", r"C:\Program Files\GitHub CLI\gh.exe"])


def run(cmd: list[str], cwd: str | None = None, stdin: str | None = None, timeout: int = 120) -> tuple[int, str]:
    r = subprocess.run(cmd, cwd=cwd, input=stdin, capture_output=True, text=True,
                       timeout=timeout, creationflags=NO_WINDOW, encoding="utf-8", errors="replace")
    return r.returncode, ((r.stdout or "") + (r.stderr or "")).strip()
