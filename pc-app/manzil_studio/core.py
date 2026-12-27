"""Manzil Studio core: everything except the window.

Kept separate from the UI so it can be tested without a screen or the internet.
"""

from __future__ import annotations

import base64
import ctypes
import ctypes.wintypes
import hashlib
import hmac
import html
import json
import os
import re
import secrets
import shutil
import subprocess
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path

DEFAULT_PASSWORD = "password"
DEFAULT_MODEL = "gemini-helium"
REPO_SLUG = "irtaza1849/manzil"
STEP_TYPES = {"goal", "idea", "example", "recall", "timeline", "order", "quiz", "summary", "deeper", "sources"}
NO_WINDOW = 0x08000000 if os.name == "nt" else 0  # keeps black console windows from flashing


# ---------------------------------------------------------------- settings

def home_dir() -> Path:
    """Where settings live. MANZIL_STUDIO_HOME overrides it (used by the tests)."""
    base = os.environ.get("MANZIL_STUDIO_HOME") or os.path.join(os.environ.get("APPDATA", str(Path.home())), "ManzilStudio")
    p = Path(base)
    p.mkdir(parents=True, exist_ok=True)
    return p


class _Blob(ctypes.Structure):
    _fields_ = [("cbData", ctypes.wintypes.DWORD), ("pbData", ctypes.POINTER(ctypes.c_char))]


def _dpapi(data: bytes, protect: bool) -> bytes:
    """Windows DPAPI: only this Windows user on this PC can decrypt."""
    crypt32 = ctypes.windll.crypt32
    kernel32 = ctypes.windll.kernel32
    buf = ctypes.create_string_buffer(data, len(data))
    src = _Blob(len(data), ctypes.cast(buf, ctypes.POINTER(ctypes.c_char)))
    out = _Blob()
    fn = crypt32.CryptProtectData if protect else crypt32.CryptUnprotectData
    ok = fn(ctypes.byref(src), None, None, None, None, 0x1, ctypes.byref(out))  # 0x1 = no UI
    if not ok:
        raise OSError("Windows could not " + ("protect" if protect else "unprotect") + " the key")
    try:
        return ctypes.string_at(out.pbData, out.cbData)
    finally:
        kernel32.LocalFree(out.pbData)


def protect(text: str) -> str:
    return base64.b64encode(_dpapi(text.encode(), True)).decode()


def unprotect(blob: str) -> str:
    return _dpapi(base64.b64decode(blob), False).decode()


def _pbkdf2(pw: str, salt: bytes) -> bytes:
    return hashlib.pbkdf2_hmac("sha256", pw.encode(), salt, 200_000)


@dataclass
class Settings:
    repo_path: str = ""
    model: str = DEFAULT_MODEL
    pw_salt: str = ""
    pw_hash: str = ""
    key_blob: str = ""
    extra: dict = field(default_factory=dict)

    @staticmethod
    def file() -> Path:
        return home_dir() / "settings.json"

    @classmethod
    def load(cls) -> "Settings":
        try:
            d = json.loads(cls.file().read_text(encoding="utf-8"))
        except (OSError, ValueError):
            d = {}
        s = cls(**{k: d.get(k, getattr(cls(), k)) for k in ("repo_path", "model", "pw_salt", "pw_hash", "key_blob", "extra")})
        if not s.repo_path:
            s.repo_path = guess_repo()
        return s

    def save(self) -> None:
        self.file().write_text(json.dumps(self.__dict__, indent=1), encoding="utf-8")

    # password gate (owner's design: starts as "password", must be changed on first use)
    @property
    def password_is_default(self) -> bool:
        return not self.pw_hash

    def check_password(self, pw: str) -> bool:
        if not self.pw_hash:
            return pw == DEFAULT_PASSWORD
        return hmac.compare_digest(base64.b64decode(self.pw_hash), _pbkdf2(pw, base64.b64decode(self.pw_salt)))

    def set_password(self, pw: str) -> None:
        if len(pw) < 6 or pw == DEFAULT_PASSWORD:
            raise ValueError("Use at least 6 characters, and not \"password\".")
        salt = secrets.token_bytes(16)
        self.pw_salt = base64.b64encode(salt).decode()
        self.pw_hash = base64.b64encode(_pbkdf2(pw, salt)).decode()
        self.save()

    # API key
    @property
    def has_key(self) -> bool:
        return bool(self.key_blob)

    def api_key(self) -> str:
        return unprotect(self.key_blob) if self.key_blob else ""

    def set_api_key(self, key: str) -> None:
        key = key.strip()
        if len(key) < 20 or any(c.isspace() for c in key):
            raise ValueError("That does not look like an API key.")
        self.key_blob = protect(key)
        self.save()

    def key_hint(self) -> str:
        k = self.api_key() if self.key_blob else ""
        return ("••••" + k[-4:]) if k else "Not added"


def guess_repo() -> str:
    """The Manzil folder: next to the program while developing, or the owner's usual place."""
    for p in (Path(__file__).resolve().parents[2], Path(r"D:\Irtaza\Manzil")):
        if (p / "content" / "index.json").is_file():
            return str(p)
    return ""


# ---------------------------------------------------------------- lessons

class LessonError(ValueError):
    pass


def validate_lesson(d: dict) -> list[str]:
    """Same rules as the Android app's reader, plus content rules from the plan. Returns problems (empty = OK)."""
    p: list[str] = []

    def need(obj, key, kind, where):
        if key not in obj:
            p.append(f"{where}: missing \"{key}\"")
            return None
        if not isinstance(obj[key], kind):
            p.append(f"{where}: \"{key}\" has the wrong type")
            return None
        return obj[key]

    if not isinstance(d, dict):
        return ["The lesson must be a JSON object."]
    lid = need(d, "id", str, "lesson")
    if lid and not re.fullmatch(r"l\d{3,}", lid):
        p.append("lesson: id must look like l011")
    need(d, "title", str, "lesson")
    need(d, "subject", str, "lesson")
    m = d.get("minutes", 7)
    if not isinstance(m, int) or not 3 <= m <= 15:
        p.append("lesson: minutes should be a whole number from 3 to 15 (units are 5 to 8 minutes)")
    for i, g in enumerate(d.get("glossary", []) or []):
        if not isinstance(g, dict) or not g.get("word") or not g.get("urdu"):
            p.append(f"glossary {i + 1}: needs word and urdu")
    steps = need(d, "steps", list, "lesson") or []
    if not steps:
        p.append("lesson: no steps")
    kinds = []
    for i, s in enumerate(steps):
        w = f"step {i + 1}"
        if not isinstance(s, dict):
            p.append(f"{w}: must be an object")
            continue
        t = s.get("type")
        kinds.append(t)
        if t not in STEP_TYPES:
            p.append(f"{w}: unknown type {t!r}")
            continue
        if t in ("goal", "idea", "example"):
            need(s, "body", str, w)
        elif t == "recall":
            need(s, "prompt", str, w); need(s, "answer", str, w)
        elif t == "timeline":
            for j, it in enumerate(need(s, "items", list, w) or []):
                if not isinstance(it, dict) or not it.get("year") or not it.get("text"):
                    p.append(f"{w} item {j + 1}: needs year and text")
        elif t == "order":
            items = need(s, "items", list, w) or []
            if len(items) < 2:
                p.append(f"{w}: order needs at least 2 items")
        elif t == "quiz":
            qs = need(s, "questions", list, w) or []
            if not qs:
                p.append(f"{w}: quiz has no questions")
            for j, q in enumerate(qs):
                qw = f"{w} question {j + 1}"
                if not isinstance(q, dict):
                    p.append(f"{qw}: must be an object"); continue
                need(q, "q", str, qw)
                opts = need(q, "options", list, qw) or []
                a = q.get("answer")
                if len(opts) < 2:
                    p.append(f"{qw}: needs at least 2 options")
                if not isinstance(a, int) or not 0 <= a < len(opts):
                    p.append(f"{qw}: answer must be the number of the right option, counting from 0")
        elif t == "summary":
            need(s, "points", list, w)
        elif t == "deeper":
            need(s, "body", str, w)
        elif t == "sources":
            items = need(s, "items", list, w) or []
            if not items:
                p.append(f"{w}: list at least one source")
            for j, it in enumerate(items):
                if not isinstance(it, dict) or not it.get("title"):
                    p.append(f"{w} source {j + 1}: needs a title")
    for must in ("goal", "quiz", "summary", "sources"):
        if steps and must not in kinds:
            p.append(f"lesson: a \"{must}\" step is required by the lesson plan")
    return p


def preview_text(d: dict) -> str:
    """A readable version of a lesson, for checking before publishing."""
    out = [f"{d.get('title', '?')}  ({d.get('subject', '')}, {d.get('minutes', '?')} min)", ""]
    if d.get("review"):
        out += [f"[{d['review']}]", ""]
    for s in d.get("steps", []):
        t = s.get("type")
        out.append(f"== {s.get('title') or t} ({t}) ==")
        if t in ("goal", "idea", "example", "deeper"):
            out.append(s.get("body", ""))
            if s.get("cssQuestion"):
                out.append("Exam question: " + s["cssQuestion"])
        elif t == "recall":
            out += [s.get("prompt", ""), "  Answer: " + s.get("answer", "")]
        elif t == "timeline":
            out += [f"  {i.get('year')}: {i.get('text')}" for i in s.get("items", [])]
        elif t == "order":
            out += [s.get("prompt", "")] + [f"  {n + 1}. {i}" for n, i in enumerate(s.get("items", []))]
        elif t == "quiz":
            for q in s.get("questions", []):
                out.append("Q: " + q.get("q", ""))
                for n, o in enumerate(q.get("options", [])):
                    out.append(("  * " if n == q.get("answer") else "    ") + str(o))
                if q.get("explain"):
                    out.append("  Why: " + q["explain"])
        elif t == "summary":
            out += ["  • " + x for x in s.get("points", [])]
        elif t == "sources":
            out += [f"  - {i.get('title')} {i.get('url', '')}  {i.get('note', '')}" for i in s.get("items", [])]
        out.append("")
    if d.get("glossary"):
        out.append("== Glossary ==")
        out += [f"  {g.get('word')} = {g.get('urdu')}  ({g.get('meaning', '')})" for g in d["glossary"]]
    return "\n".join(out)


class Repo:
    """The lessons folder of the Manzil repository."""

    def __init__(self, path: str):
        self.root = Path(path)
        self.content = self.root / "content"
        if not (self.content / "index.json").is_file():
            raise FileNotFoundError(f"No content/index.json in {path}. Choose the Manzil folder in Settings.")

    def index(self) -> dict:
        return json.loads((self.content / "index.json").read_text(encoding="utf-8"))

    def lesson(self, lid: str) -> dict:
        return json.loads((self.content / "lessons" / f"{lid}.json").read_text(encoding="utf-8"))

    def next_id(self) -> str:
        nums = [int(p.stem[1:]) for p in (self.content / "lessons").glob("l*.json") if p.stem[1:].isdigit()]
        return f"l{(max(nums) + 1 if nums else 1):03d}"

    def save_lesson(self, d: dict, add_to_syllabus: bool = True) -> Path:
        problems = validate_lesson(d)
        if problems:
            raise LessonError("\n".join(problems))
        path = self.content / "lessons" / f"{d['id']}.json"
        path.write_text(json.dumps(d, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        idx = self.index()
        info = {"id": d["id"], "title": d["title"], "subject": d["subject"], "minutes": d.get("minutes", 7)}
        idx["lessons"] = [x for x in idx["lessons"] if x["id"] != d["id"]] + [info]
        idx["lessons"].sort(key=lambda x: x["id"])
        if add_to_syllabus and d["id"] not in idx["syllabus"]:
            idx["syllabus"].append(d["id"])
        idx["version"] = int(idx.get("version", 1)) + 1
        from datetime import date
        idx["updated"] = date.today().isoformat()
        (self.content / "index.json").write_text(json.dumps(idx, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
        return path

    def move_in_syllabus(self, lid: str, delta: int) -> None:
        idx = self.index()
        s = idx["syllabus"]
        if lid not in s:
            return
        i = s.index(lid)
        j = max(0, min(len(s) - 1, i + delta))
        s.insert(j, s.pop(i))
        idx["version"] = int(idx.get("version", 1)) + 1
        (self.content / "index.json").write_text(json.dumps(idx, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


# ---------------------------------------------------------------- tools on this PC

def find_tool(name: str, extra: list[str]) -> str | None:
    found = shutil.which(name)
    if found:
        return found
    for p in extra:
        if Path(p).is_file():
            return p
    return None


def git_path() -> str | None:
    return find_tool("git", [r"E:\Irtaza\tools\Git\cmd\git.exe", r"C:\Program Files\Git\cmd\git.exe"])


def gh_path() -> str | None:
    return find_tool("gh", [r"D:\Irtaza\softwares\gh\bin\gh.exe", r"C:\Program Files\GitHub CLI\gh.exe"])


def run(cmd: list[str], cwd: str | None = None, stdin: str | None = None, timeout: int = 120) -> tuple[int, str]:
    r = subprocess.run(cmd, cwd=cwd, input=stdin, capture_output=True, text=True, timeout=timeout, creationflags=NO_WINDOW)
    return r.returncode, (r.stdout + r.stderr).strip()


def publish(repo_path: str, message: str, push: bool = True) -> str:
    git = git_path()
    if not git:
        raise RuntimeError("Git was not found on this PC.")
    log = []
    for cmd in (["add", "content"], ["commit", "-m", message]):
        code, out = run([git, *cmd], cwd=repo_path)
        log.append(out)
        if code != 0 and "nothing to commit" not in out:
            raise RuntimeError(out)
    if push:
        code, out = run([git, "push"], cwd=repo_path, timeout=300)
        log.append(out)
        if code != 0:
            raise RuntimeError("Saved on this PC, but upload failed:\n" + out)
    return "\n".join(x for x in log if x)


def set_github_secret(key: str) -> str:
    """Updates the GEMINI_API_KEY secret used by the daily news job. The key goes through stdin, never the command line."""
    gh = gh_path()
    if not gh:
        raise RuntimeError("GitHub CLI (gh) was not found, so the GitHub secret was not changed.")
    code, out = run([gh, "secret", "set", "GEMINI_API_KEY", "--repo", REPO_SLUG], stdin=key)
    if code != 0:
        raise RuntimeError(out or "gh failed")
    return out or "GitHub secret updated."


def run_news_job() -> str:
    gh = gh_path()
    if not gh:
        raise RuntimeError("GitHub CLI (gh) was not found.")
    code, out = run([gh, "workflow", "run", "news.yml", "--repo", REPO_SLUG])
    if code != 0:
        raise RuntimeError(out)
    return "News job started on GitHub. It takes about a minute."


# ---------------------------------------------------------------- sources and Gemini

def fetch_source(url: str, limit: int = 15000) -> str:
    """Downloads a page and keeps only its readable text."""
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (Manzil Studio)"})
    with urllib.request.urlopen(req, timeout=30) as r:
        raw = r.read(3_000_000).decode(r.headers.get_content_charset() or "utf-8", errors="replace")
    raw = re.sub(r"(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\1>", " ", raw)
    text = html.unescape(re.sub(r"(?s)<[^>]+>", " ", raw))
    return re.sub(r"\s+", " ", text).strip()[:limit]


class Gemini:
    def __init__(self, key: str, model: str = DEFAULT_MODEL, transport=None):
        self.key, self.model = key, model or DEFAULT_MODEL
        self.transport = transport or self._http

    def _http(self, url: str, body: dict, headers: dict) -> dict:
        req = urllib.request.Request(url, data=json.dumps(body).encode(), method="POST", headers=headers)
        with urllib.request.urlopen(req, timeout=180) as r:
            return json.loads(r.read())

    def ask(self, prompt: str, json_out: bool = True) -> str:
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{self.model}:generateContent"
        body = {"contents": [{"role": "user", "parts": [{"text": prompt}]}],
                "generationConfig": {"temperature": 0.2, **({"responseMimeType": "application/json"} if json_out else {})}}
        res = self.transport(url, body, {"Content-Type": "application/json", "x-goog-api-key": self.key})
        try:
            return "".join(p.get("text", "") for p in res["candidates"][0]["content"]["parts"])
        except (KeyError, IndexError):
            raise RuntimeError("Gemini gave no answer: " + json.dumps(res)[:300])


def parse_json(text: str) -> dict:
    t = re.sub(r"^\s*```(?:json)?|```\s*$", "", text.strip())
    return json.loads(t)


DRAFT_PROMPT = """You write one short lesson for Manzil, a study app for Pakistan's CSS exam.
Topic: {topic}
Subject (CSS paper): {subject}
Owner's notes: {notes}

RULES
- Use ONLY facts found in the SOURCES below. Do not add outside facts, dates, numbers or quotes.
- Write in simple English for a 12-year-old reader; short sentences. Explain every hard word.
- One idea only, 5 to 8 minutes. Use a Pakistani example where it fits.
- Never copy sentences from a source; write in your own words.
- Set "review" to: "Needs owner review. Drafted by AI from the listed sources."
- Mark any statement the sources do not clearly support with "(Needs review)".

FORMAT: return JSON only, exactly like this example lesson (same keys and step types, in this order:
goal, recall, idea, timeline or example, order (optional), example, quiz with 4 to 5 questions, summary, deeper, sources).
Quiz "answer" is the number of the right option counting from 0. Add a "glossary" with 2 to 4 hard words and their Urdu.
Use id "{lid}".

EXAMPLE LESSON:
{example}

SOURCES:
{sources}
"""

CHECK_PROMPT = """You are a strict fact checker for a CSS exam study app.
Compare the LESSON with the SOURCES. List every statement in the lesson that the sources do not support,
every wrong date, name or number, and every quiz answer that is wrong.

Return JSON only: {{"verdict": "ok" or "needs changes", "issues": [{{"where": "...", "claim": "...", "problem": "...", "fix": "..."}}]}}

LESSON:
{lesson}

SOURCES:
{sources}
"""


def draft_lesson(gemini: Gemini, repo: Repo, lid: str, topic: str, subject: str, notes: str, sources: list[tuple[str, str]]) -> dict:
    """sources: (url, text). Returns the lesson dict (not saved)."""
    if not sources:
        raise ValueError("Add at least one source link. Lessons are written only from sources.")
    example = json.dumps(repo.lesson("l001"), ensure_ascii=False, indent=1)
    src = "\n\n".join(f"[{n + 1}] {u}\n{t}" for n, (u, t) in enumerate(sources))
    d = parse_json(gemini.ask(DRAFT_PROMPT.format(topic=topic, subject=subject, notes=notes or "-", lid=lid, example=example, sources=src)))
    d["id"] = lid
    d.setdefault("subject", subject)
    d["review"] = "Needs owner review. Drafted by AI from the listed sources."
    return d


def fact_check(gemini: Gemini, lesson: dict, sources: list[tuple[str, str]]) -> dict:
    src = "\n\n".join(f"[{n + 1}] {u}\n{t}" for n, (u, t) in enumerate(sources))
    return parse_json(gemini.ask(CHECK_PROMPT.format(lesson=json.dumps(lesson, ensure_ascii=False, indent=1), sources=src)))
