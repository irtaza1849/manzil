import json
import shutil
from pathlib import Path

import keyring
import pytest
from keyring.backend import KeyringBackend

ROOT = Path(__file__).resolve().parents[2]


class MemoryKeyring(KeyringBackend):
    priority = 1

    def __init__(self):
        super().__init__()
        self.d = {}

    def get_password(self, service, username):
        return self.d.get((service, username))

    def set_password(self, service, username, password):
        self.d[(service, username)] = password

    def delete_password(self, service, username):
        from keyring.errors import PasswordDeleteError
        if (service, username) not in self.d:
            raise PasswordDeleteError("missing")
        del self.d[(service, username)]


@pytest.fixture(autouse=True)
def home(tmp_path, monkeypatch):
    h = tmp_path / "home"
    h.mkdir()
    monkeypatch.setenv("MANZIL_STUDIO_HOME", str(h))
    keyring.set_keyring(MemoryKeyring())
    # Tests must never reach GitHub, Git or the real Credential Manager.
    import manzil_studio.config as config
    import manzil_studio.keys as keys
    import manzil_studio.publisher as publisher

    def no_run(*a, **k):
        raise AssertionError("tests must not run external programs")
    for mod in (config, keys, publisher):
        monkeypatch.setattr(mod, "run", no_run)
    monkeypatch.setattr(config, "gh_path", lambda: None)
    monkeypatch.setattr(keys, "gh_path", lambda: None)
    monkeypatch.setattr(publisher, "git_path", lambda: None)
    import manzil_studio.autostart as autostart
    monkeypatch.setattr(autostart, "set_on", lambda on: None)
    # No real network: only httpx.MockTransport (fake GitHub/Gemini) may answer.
    import httpx

    def no_network(self, request):
        raise httpx.ConnectError(f"tests must not use the network ({request.url.host})")
    monkeypatch.setattr(httpx.HTTPTransport, "handle_request", no_network)
    return h


@pytest.fixture
def repo(tmp_path):
    r = tmp_path / "repo"
    (r / "content").mkdir(parents=True)
    (r / ".git").mkdir()          # looks like the owner's Git checkout (git itself is blocked below)
    shutil.copytree(ROOT / "content" / "lessons", r / "content" / "lessons")
    shutil.copy(ROOT / "content" / "vocab.json", r / "content" / "vocab.json")
    return r


@pytest.fixture
def settings(repo):
    from manzil_studio.config import Settings
    s = Settings.load()
    s.repo = str(repo)
    s.auto_publish = True
    s.publish_every_min = 0
    s.save()
    return s


@pytest.fixture
def store(home):
    from manzil_studio.store import Store
    s = Store(home / "studio.db")
    yield s
    s.close()


SOURCE_TEXT = ("Rule 14 of the COLREGs covers the head-on situation. When two power-driven vessels are meeting on "
               "reciprocal or nearly reciprocal courses so as to involve risk of collision, each shall alter her course "
               "to starboard so that each shall pass on the port side of the other. The Convention was adopted in 1972 "
               "and entered into force in 1977. Such a situation exists when a vessel sees the other ahead and by night "
               "sees the masthead lights of the other in a line or nearly in a line and or both sidelights.")


def good_draft(chunk_id: str, year: str = "1972") -> dict:
    return {
        "title": "Meeting head-on", "minutes": 6,
        "goal": "Know what both ships must do when they meet head-on.",
        "recall": [{"prompt": "Which side is red on a ship?", "answer": "Port"}],
        "idea": f"Rule 14 deals with two power-driven vessels meeting on reciprocal courses. Each alters to starboard and "
                f"they pass port to port. The rules were adopted in {year}.",
        "visual": {"layout": "carousel", "figures": [
            {"kind": "colregs", "caption": "Head-on at night", "spec": {"situation": "head-on", "giveWay": "both"}},
            {"kind": "colregs", "caption": "Seen from ahead", "spec": {"vessel": "power-under50", "aspect": "bow"}}]},
        "activity": {"kind": "order", "prompt": "Put the actions in order.",
                     "items": ["See both sidelights", "Judge risk of collision", "Alter to starboard"]},
        "example": "A Pakistani merchant ship leaving Karachi meets another ship head-on in the channel.",
        "quiz": [{"q": "In a head-on situation each vessel alters to:", "options": ["Starboard", "Port", "Stop", "Astern"],
                  "answer": 0, "why": "Rule 14."},
                 {"q": "They pass:", "options": ["Port to port", "Starboard to starboard", "Bow to stern", "Any side"], "answer": 0},
                 {"q": "Rule 14 is about:", "options": ["Head-on", "Overtaking", "Crossing", "Anchoring"], "answer": 0}],
        "summary": ["Both alter to starboard.", "Pass port to port."],
        "sources": [{"id": chunk_id}],
        "deeper": "Rule 14 applies to power-driven vessels.", "examQuestion": "Explain Rule 14.",
        "glossary": [{"word": "reciprocal", "urdu": "متقابل", "meaning": "opposite in direction"}],
    }


class FakeAI:
    """Answers the three prompt types like Gemini would."""

    def __init__(self, chunk_id: str, verdicts: list[bool], year: str = "1972"):
        self.chunk_id, self.verdicts, self.year = chunk_id, list(verdicts), year
        self.calls = []

    def __call__(self, url, body, headers):
        prompt = body["contents"][0]["parts"][0]["text"]
        self.calls.append(prompt[:40])
        if "plan the syllabus" in prompt:
            out = {"modules": [{"title": "Meeting situations", "lessons": [
                {"title": "Meeting head-on", "brief": "Rule 14"}]}]}
        elif "write one 6-minute lesson" in prompt:
            out = good_draft(self.chunk_id, self.year)
        else:
            ok = self.verdicts.pop(0) if self.verdicts else True
            out = {"passed": ok, "score": 95 if ok else 40,
                   "claims": [{"text": "alter to starboard", "supported": ok, "source": self.chunk_id}],
                   "problems": [] if ok else ["Claim not supported"], "fixes": [] if ok else ["Cite the rule text"]}
        return 200, {"candidates": [{"content": {"parts": [{"text": json.dumps(out)}]}}]}
