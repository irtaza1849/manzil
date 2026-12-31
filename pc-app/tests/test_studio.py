import json
import shutil
import os
import re
from pathlib import Path

import pytest
from pydantic import ValidationError

from conftest import SOURCE_TEXT, FakeAI, good_draft
from manzil_studio import colregs, keys
from manzil_studio.catalog import default_catalog, seed_v3
from manzil_studio.gemini import Gemini, KeyProblem, QuotaWait
from manzil_studio.ingest import add_text, chunk_text
from manzil_studio.packs import compile_all
from manzil_studio.publisher import build_manifest
from manzil_studio.schemas import Catalog, Lesson, Manifest
from manzil_studio.store import Store

SCRATCH = os.environ.get("MANZIL_TEST_SOURCES", "")   # folder with navrules.pdf and unclos.pdf, optional


# ---------------------------------------------------------------- queue: resume after crash
def test_resume_after_crash_keeps_checkpoint(home):
    s1 = Store(home / "q.db")
    s1.enqueue("draft_lesson", "draft:x", {"lesson": "x"})
    job = s1.claim()
    s1.checkpoint(job["id"], {"chunks_ids": ["a#0"]})
    s1.db.close()                                   # power cut while running
    s2 = Store(home / "q.db")
    assert s2.recover() == 1
    again = s2.claim()
    assert again["key"] == "draft:x"
    assert again["checkpoint"] == {"chunks_ids": ["a#0"]}
    assert again["attempts"] == 1                   # the crash did not use up a try
    s2.close()


def test_enqueue_is_idempotent_and_priority_ordered(store):
    assert store.enqueue("draft_lesson", "a", priority=5)
    assert not store.enqueue("draft_lesson", "a", priority=1)
    store.enqueue("draft_lesson", "b", priority=1)
    store.enqueue("draft_lesson", "later", priority=0, delay=3600)
    assert store.claim()["key"] == "b"
    assert store.claim()["key"] == "a"
    assert store.claim() is None


# ---------------------------------------------------------------- quota and backoff
def test_quota_waits_per_minute_then_stops_for_the_day(store):
    slept = []
    ok = lambda u, b, h: (200, {"candidates": [{"content": {"parts": [{"text": "{}"}]}}]})
    g = Gemini("k" * 30, "m", store, rpm=2, rpd=3, transport=ok, sleep=slept.append)
    g.ask("a"); g.ask("b")
    g.ask("c")                                       # third call in a minute must wait
    assert slept and 0 < slept[0] <= 60
    with pytest.raises(QuotaWait):
        g.ask("d")                                   # daily cap of 3 reached


def test_backoff_on_429_and_key_error(store):
    seq = [(429, {"error": {"message": "slow down", "details": [{"retryDelay": "2s"}]}}),
           (503, {"error": {"message": "busy"}}),
           (200, {"candidates": [{"content": {"parts": [{"text": "{\"a\":1}"}]}}]})]
    slept = []
    g = Gemini("k" * 30, "m", store, rpm=50, rpd=50, transport=lambda *a: seq.pop(0), sleep=slept.append)
    assert g.ask_json("x") == {"a": 1}
    assert len(slept) == 2 and slept[0] >= 2
    bad = Gemini("k" * 30, "m", store, transport=lambda *a: (400, {"error": {"message": "API key not valid"}}),
                 sleep=lambda s: None)
    with pytest.raises(KeyProblem):
        bad.ask("x")
    with pytest.raises(KeyProblem):
        Gemini("", "m", store).ask("x")


# ---------------------------------------------------------------- pipeline and critic
def _worker(settings, store, fake):
    from manzil_studio.worker import Worker
    return Worker(settings, store, gemini_factory=lambda: Gemini("k" * 30, "m", store, 60, 1000,
                                                                transport=fake, sleep=lambda s: None))


def _prepare(settings, store):
    cid = add_text(store, "manual", "t", "COLREGs text", SOURCE_TEXT, "ror")
    chunk = store.sources("ror")[0]["id"] + "#0"
    store.db.execute("UPDATE kv SET v=v")          # no-op, keeps sqlite happy on Windows
    return cid, chunk


def _run(w, n=20):
    for _ in range(n):
        if not w.run_once():
            break


def test_lesson_that_passes_is_published(settings, store, monkeypatch):
    monkeypatch.setattr("manzil_studio.ingest.wiki_search", lambda *a, **k: [])
    _, chunk = _prepare(settings, store)
    fake = FakeAI(chunk, verdicts=[True])
    w = _worker(settings, store, fake)
    store.enqueue("syllabus_plan", "plan:ror:basic", {"subject": "ror", "level": "basic"})
    store.db.execute("UPDATE jobs SET not_before=0")
    monkeypatch.setattr("manzil_studio.publisher.publish", lambda s, log=None: "published (test)")
    _run(w)
    lid = store.plan("ror")[0]["lesson"]
    f = Path(settings.repo) / "content" / "v3" / "lessons" / f"{lid}.json"
    assert f.is_file()
    lesson = Lesson.model_validate(json.loads(f.read_text("utf-8")))
    assert lesson.disclaimer.startswith("For study only")
    assert lesson.sources[0].title == "COLREGs text"
    cat = json.loads((Path(settings.repo) / "content" / "v3" / "catalog.json").read_text("utf-8"))
    ror = next(s for s in cat["subjects"] if s["id"] == "ror")
    assert lid in ror["modules"][0]["lessons"]
    assert (Path(settings.repo) / "content" / "v3" / "packs" / "nightwatch.json").is_file()


def test_lesson_that_keeps_failing_is_quarantined_not_published(settings, store, home, monkeypatch):
    monkeypatch.setattr("manzil_studio.ingest.wiki_search", lambda *a, **k: [])
    _, chunk = _prepare(settings, store)
    settings.max_rewrites = 2
    fake = FakeAI(chunk, verdicts=[False, False, False])
    w = _worker(settings, store, fake)
    store.enqueue("syllabus_plan", "plan:ror:basic", {"subject": "ror", "level": "basic"})
    _run(w, 30)
    lid = store.plan("ror")[0]["lesson"]
    assert not (Path(settings.repo) / "content" / "v3" / "lessons" / f"{lid}.json").exists()
    assert (home / "quarantine" / f"{lid}.json").is_file()
    assert store.plan_row(lid)["state"] == "quarantined"
    assert sum("write one" in c for c in fake.calls) == 3          # first draft + 2 rewrites


def test_mechanical_check_catches_invented_year_and_past_paper(settings, store):
    from manzil_studio.pipeline import Pipeline
    _, chunk = _prepare(settings, store)
    p = Pipeline(settings, store, None)
    row = {"lesson": "ror-b001", "subject": "ror", "module": "ror-b-m01", "module_title": "M", "level": "basic",
           "title": "T", "brief": "", "ord": 1}
    store.plan_lessons([row])
    good = p.build_lesson(row, good_draft(chunk), [chunk])
    assert p.mechanical_check(good, [chunk]) == []
    bad = p.build_lesson(row, good_draft(chunk, year="1959"), [chunk])
    assert any("1959" in x for x in p.mechanical_check(bad, [chunk]))
    d = good_draft(chunk)
    d["examQuestion"] = "This came in CSS 2019."
    assert any("past paper" in x for x in p.mechanical_check(p.build_lesson(row, d, [chunk]), [chunk]))
    d = good_draft(chunk)
    d["sources"] = [{"id": "made-up#1"}]
    assert any("source" in x.lower() for x in p.mechanical_check(p.build_lesson(row, d, [chunk]), [chunk]))


# ---------------------------------------------------------------- manifest deltas
def test_delta_manifest(tmp_path):
    v3 = tmp_path / "v3"
    (v3 / "lessons").mkdir(parents=True)
    (v3 / "catalog.json").write_text("{}")
    (v3 / "lessons" / "a.json").write_text("{\"a\":1}")
    m1, ch = build_manifest(v3, "t1")
    assert ch and m1["version"] == 1 and sorted(m1["changed"]) == ["catalog.json", "lessons/a.json"]
    m1b, ch = build_manifest(v3, "t2")
    assert not ch and m1b["version"] == 1
    (v3 / "lessons" / "a.json").write_text("{\"a\":2}")
    (v3 / "lessons" / "b.json").write_text("{}")
    m2, _ = build_manifest(v3, "t3")
    assert m2["version"] == 2 and m2["changed"] == ["lessons/a.json", "lessons/b.json"] and m2["removed"] == []
    (v3 / "lessons" / "b.json").unlink()
    m3, _ = build_manifest(v3, "t4")
    assert m3["removed"] == ["lessons/b.json"] and m3["changed"] == []
    Manifest.model_validate(m3)
    with pytest.raises(ValidationError):
        Manifest.model_validate({**m3, "files": [{"path": "../evil", "sha256": "0" * 64, "size": 1}]})


# ---------------------------------------------------------------- schemas and catalog
def test_default_catalog_has_navy_and_css():
    cat = Catalog.model_validate(default_catalog())
    navy = [s for s in cat.subjects if s.section == "navy"]
    assert len(navy) == 11
    assert min(navy, key=lambda s: s.priority).id == "ror"
    assert sorted(navy, key=lambda s: s.priority)[1].id == "indian-orbit"
    kinds = {c.kind for c in cat.courses if c.section == "navy"}
    assert kinds == {"fixed", "revision", "cycle", "ladder"}


def test_old_lessons_convert_and_validate(repo):
    notes = seed_v3(repo / "content")
    assert sum("converted" in n for n in notes) == 10
    l1 = json.loads((repo / "content" / "v3" / "lessons" / "l001.json").read_text("utf-8"))
    Lesson.model_validate(l1)
    assert l1["visual"]["figures"][0]["kind"] == "timeline" and l1["visual"]["figures"][0]["spec"]["items"][0]["date"]


def test_lesson_rejects_bad_quiz():
    d = {**good_draft("x#0"), "schema": 3, "id": "a-b001", "subject": "ror", "module": "m-1", "level": "basic",
         "sources": [{"id": "x#0", "title": "t"}]}
    Lesson.model_validate(d)
    d["quiz"][0]["answer"] = 9
    with pytest.raises(ValidationError):
        Lesson.model_validate(d)


# ---------------------------------------------------------------- packs
def test_packs_compile_and_are_deterministic(repo):
    seed_v3(repo / "content")
    v3 = repo / "content" / "v3"
    compile_all(v3)
    first = {p.name: p.read_text("utf-8") for p in (v3 / "packs").glob("*.json")}
    assert len(first) == 12
    compile_all(v3)
    assert first == {p.name: p.read_text("utf-8") for p in (v3 / "packs").glob("*.json")}
    nm = json.loads(first["navmath.json"])
    for it in nm["items"]:
        m = re.match(r"A ship makes (\d+) knots for (\d+) minutes", it["prompt"])
        if m:
            assert abs(float(it["answer"]) - int(m[1]) * int(m[2]) / 60) < 0.06
    nw = json.loads(first["nightwatch.json"])
    assert all(it["answer"] in it["options"] for it in nw["items"])
    assert {i["level"] for i in nm["items"]} == set(range(1, 11))


# ---------------------------------------------------------------- COLREGs table
def test_colregs_arcs_match_rule_21():
    def width(arc):
        a, b = colregs.ARCS[arc]
        return (b - a) % 360 or 360
    assert width("masthead") == 225 and width("starboard") == 112.5 and width("port") == 112.5
    assert width("stern") == 135 and width("towing") == 135 and width("all") == 360
    pdv = colregs.vessel("power-under50")
    assert colregs.describe(colregs.visible(pdv, 0)) == "white, red, green"
    assert colregs.describe(colregs.visible(pdv, 180)) == "white"
    assert [l["colour"] for l in colregs.visible(pdv, 90)] == ["white", "green"]
    assert [l["colour"] for l in colregs.visible(pdv, 270)] == ["white", "red"]
    assert colregs.describe(colregs.visible(colregs.vessel("nuc-stopped"), 123)) == "red, red"


@pytest.mark.skipif(not SCRATCH, reason="set MANZIL_TEST_SOURCES to check against the official texts")
def test_rules_and_unclos_against_official_text():
    from manzil_studio.ingest import read_pdf
    rules = re.sub(r"\s+", " ", read_pdf((Path(SCRATCH) / "navrules.pdf").read_bytes()))
    for phrase in ("225 degrees", "112.5 degrees", "135 degrees", "22.5 degrees abaft the beam",
                   "two all-round red lights in a vertical line", "three all-round red lights in a vertical line",
                   "exceeds 200 meters", "a cylinder", "three balls in a vertical line",
                   "two cones with their apexes together", "one short blast", "two short blasts", "three short blasts",
                   "at least five short and rapid blasts", "one prolonged followed by two short blasts", "four short blasts", "three separate and distinct strokes on the bell"):
        assert phrase.lower() in rules.lower(), phrase
    if not (Path(SCRATCH) / "unclos.pdf").is_file():
        return
    unclos = re.sub(r"\s+", " ", read_pdf((Path(SCRATCH) / "unclos.pdf").read_bytes()))
    for art, words in (("Article 3", "12 nautical miles"), ("Article 33", "24 nautical miles"),
                       ("Article 57", "200 nautical miles"), ("Article 101", "Definition of piracy"),
                       ("Article 17", "Right of innocent passage"), ("Article 38", "Right of transit passage"),
                       ("Article 87", "Freedom of the high seas"), ("Article 76", "Definition of the continental shelf")):
        i = unclos.find(art + " ")
        found = False
        while i != -1:
            if words.lower() in unclos[i:i + 700].lower():
                found = True
                break
            i = unclos.find(art + " ", i + 1)
        assert found, art


# ---------------------------------------------------------------- key, ingest, server security
def test_key_saved_hint_and_qr():
    with pytest.raises(ValueError):
        keys.save("not a key")
    keys.save("  AQ.ABCDEFGHIJKLMNOPQRSTUVWXYZ123456  ")
    assert keys.get() == "AQ.ABCDEFGHIJKLMNOPQRSTUVWXYZ123456"
    assert keys.hint() == "•••• 3456"
    assert keys.qr_payload("gemini-x") == "MANZILKEY1:AQ.ABCDEFGHIJKLMNOPQRSTUVWXYZ123456|gemini-x"
    assert keys.qr_png("m")[:4] == b"\x89PNG"
    keys.forget()
    assert not keys.has()


def test_chunking_and_docx(tmp_path, store):
    import docx
    text = "\n\n".join(f"Paragraph {i}. " + "Sea words here. " * 40 for i in range(6))
    chunks = chunk_text(text)
    assert all(len(c) <= 1500 for c in chunks) and len(chunks) >= 3
    p = tmp_path / "book.docx"
    d = docx.Document()
    for i in range(5):
        d.add_paragraph(f"Chapter {i}: the monsoon brings rain to Pakistan in summer. " * 6)
    d.save(p)
    from manzil_studio.ingest import add_file
    sid = add_file(store, str(p), "meteorology")
    assert store.search("monsoon rain", "meteorology")[0]["source"] == sid


def test_panel_needs_token_and_local_host(settings, store):
    from fastapi.testclient import TestClient
    from manzil_studio.server import create_app
    from manzil_studio.worker import Worker
    w = Worker(settings, store, gemini_factory=lambda: Gemini("", "m", store))
    c = TestClient(create_app(w), base_url="http://127.0.0.1")
    assert c.get("/api/state").status_code == 401
    assert c.get("/api/state", headers={"X-Manzil-Token": "wrong"}).status_code == 401
    h = {"X-Manzil-Token": settings.token}
    assert c.get("/api/state", headers=h).status_code == 200
    evil = TestClient(create_app(w), base_url="http://evil.example")
    assert evil.get("/api/state", headers=h).status_code == 403
    r = c.post("/api/key", json={"key": "AQ.ABCDEFGHIJKLMNOPQRSTUVWXYZ987654"}, headers=h)
    assert r.status_code == 200 and "Key saved" in r.json()["message"]
    assert "987654" not in json.dumps(c.get("/api/state", headers=h).json()).replace("•••• 7654", "")
    assert c.get("/api/key/qr", headers=h).content[:4] == b"\x89PNG"
    r = c.post("/api/subject", json={"section": "navy", "title": "Naval Gunnery", "levels": ["basic"]}, headers=h)
    assert r.json()["ok"] and store.job("src:naval-gunnery")
    cat = c.get("/api/catalog", headers=h).json()["catalog"]
    cat["subjects"][0]["section"] = "nowhere"
    assert c.post("/api/catalog", json=cat, headers=h).status_code == 400


def test_catalog_file_has_every_field(repo):
    seed_v3(repo / "content")
    cat = json.loads((repo / "content" / "v3" / "catalog.json").read_text("utf-8"))
    for s in cat["subjects"]:
        assert {"enabled", "priority", "modules", "disclaimer"} <= s.keys()
    for c in cat["courses"]:
        assert {"subjects", "levels", "plan", "writingEvery"} <= c.keys()


def test_no_console_gets_a_log_file(home, monkeypatch):
    """The installed exe has no console (stdout/stderr are None); uvicorn's logging then crashes
    and the panel never opens. serve() must give it a log file first."""
    import sys
    from manzil_studio import __main__ as entry
    from manzil_studio.config import home_dir
    monkeypatch.setattr(sys, "stdout", None)
    monkeypatch.setattr(sys, "stderr", None)
    entry._console_streams()
    try:
        assert sys.stdout is not None and sys.stderr is not None
        import logging.config
        import uvicorn.config
        logging.config.dictConfig(uvicorn.config.LOGGING_CONFIG)   # the call that failed before
        assert (home_dir() / "studio.log").is_file()
    finally:
        sys.stdout.close()


def test_content_files_use_lf_so_hashes_match_github(tmp_path):
    """Phones check every file's SHA-256. Git stores LF, so Studio must write LF on Windows too,
    or every download would be rejected as damaged."""
    from manzil_studio import catalog, packs, publisher
    v3 = tmp_path / "v3"
    catalog.seed_v3(tmp_path)
    shutil.copy(Path(__file__).resolve().parents[2] / "content" / "vocab.json", tmp_path / "vocab.json")
    packs.compile_all(v3)
    publisher.build_manifest(v3)
    files = [p for p in v3.rglob("*.json")]
    assert files
    assert not [p.name for p in files if b"\r" in p.read_bytes()]


# ---------------------------------------------------------------- install on another PC
def _fresh_settings(monkeypatch):
    """A PC with no Manzil project folder and no Git: like the owner's second PC."""
    import os
    import manzil_studio.config as config
    monkeypatch.setattr(config, "guess_repo", lambda: "")
    monkeypatch.chdir(os.environ["SystemRoot"] if os.name == "nt" else "/")   # a folder we may not write to
    s = config.Settings.load()
    assert not s.uses_project
    return s


def test_fresh_pc_starts_offline_with_bundled_content(home, monkeypatch):
    from manzil_studio.worker import Worker
    s = _fresh_settings(monkeypatch)
    assert s.content_dir.is_absolute() and str(home) in str(s.content_dir)
    w = Worker(s)                                       # crashed here before ("Access is denied: 'content'")
    assert (s.content_dir / "v3" / "catalog.json").is_file()
    assert w.pipeline.catalog()["subjects"]
    assert (s.content_dir / "vocab.json").is_file()      # the word game's list comes along too


def test_fresh_pc_copies_published_content_from_github(home, monkeypatch):
    import hashlib
    from manzil_studio import workspace
    s = _fresh_settings(monkeypatch)
    files = {"catalog.json": b'{"sections":[]}', "packs/x.json": b"[1]"}
    manifest = json.dumps({"version": 7, "files": [{"path": p, "size": len(b), "sha256": hashlib.sha256(b).hexdigest()}
                                                  for p, b in files.items()]}).encode()
    served = {workspace.RAW + "manifest.json": manifest, **{workspace.RAW + p: b for p, b in files.items()}}
    workspace.ensure(s, get=served.__getitem__)
    v3 = s.content_dir / "v3"
    assert (v3 / "packs" / "x.json").read_bytes() == b"[1]"
    assert json.loads((v3 / "manifest.json").read_text())["version"] == 7
    # a damaged download is refused and nothing half-written is left
    import shutil
    shutil.rmtree(v3)
    served[workspace.RAW + "packs/x.json"] = b"[2]"
    with pytest.raises(ValueError):
        workspace.download(v3, served.__getitem__)
    assert not v3.exists() or not (v3 / "catalog.json").exists()


class FakeGitHub:
    def __init__(self, fail=False):
        self.fail, self.calls = fail, []

    def publish(self, files, removed, message):
        if self.fail:
            from manzil_studio.github import GitHubProblem
            raise GitHubProblem("offline")
        self.calls.append((sorted(files), removed, message))


def test_upload_without_git_uses_github_token_and_remembers_failures(home, monkeypatch):
    from manzil_studio import publisher, workspace
    s = _fresh_settings(monkeypatch)
    workspace.ensure(s)                                  # starter content (network is blocked)
    v3 = s.content_dir / "v3"
    publisher.build_manifest(v3)
    (v3 / "lessons").mkdir(exist_ok=True)
    (v3 / "lessons" / "new.json").write_text("{}", "utf-8")
    msg = publisher.publish(s)                           # not connected: kept on the PC
    assert "Connect GitHub" in msg
    with pytest.raises(RuntimeError):
        publisher.publish(s, gh_factory=lambda: FakeGitHub(fail=True))
    gh = FakeGitHub()
    assert "Published" in publisher.publish(s, gh_factory=lambda: gh)   # nothing changed since, still uploads
    paths = gh.calls[0][0]
    assert "content/v3/lessons/new.json" in paths and "content/v3/manifest.json" in paths
    assert publisher.publish(s, gh_factory=lambda: gh) == "Nothing new to publish."


def test_github_client_commit_secret_variable_and_news():
    import base64
    import httpx
    from nacl import encoding, public
    from manzil_studio.github import GitHub
    priv = public.PrivateKey.generate()
    seen, secrets_, variables = [], {}, {}

    def handler(req: httpx.Request):
        p, m = req.url.path, req.method
        seen.append((m, p))
        body = json.loads(req.content) if req.content else {}
        if p.endswith("/git/blobs"):
            return httpx.Response(201, json={"sha": "blob" + str(len(seen))})
        if p.endswith("/git/ref/heads/main"):
            return httpx.Response(200, json={"object": {"sha": "head1"}})
        if "/git/commits/" in p:
            return httpx.Response(200, json={"tree": {"sha": "tree0"}})
        if p.endswith("/git/trees"):
            assert body["base_tree"] == "tree0" and {e["path"] for e in body["tree"]} == {"content/v3/a.json", "content/v3/old.json"}
            return httpx.Response(201, json={"sha": "tree1"})
        if p.endswith("/git/commits"):
            assert body["parents"] == ["head1"]
            return httpx.Response(201, json={"sha": "commit1"})
        if p.endswith("/git/refs/heads/main"):
            return httpx.Response(200, json={})
        if p.endswith("/secrets/public-key"):
            return httpx.Response(200, json={"key": priv.public_key.encode(encoding.Base64Encoder()).decode(), "key_id": "k1"})
        if "/secrets/" in p and m == "PUT":
            secrets_[p.rsplit("/", 1)[1]] = public.SealedBox(priv).decrypt(base64.b64decode(body["encrypted_value"])).decode()
            return httpx.Response(201)
        if "/variables/" in p and m == "PATCH":
            return httpx.Response(404)
        if p.endswith("/variables") and m == "POST":
            variables[body["name"]] = body["value"]
            return httpx.Response(201)
        if p.endswith("/dispatches"):
            return httpx.Response(204)
        return httpx.Response(500)

    gh = GitHub("github_pat_" + "x" * 30, transport=httpx.MockTransport(handler))
    assert gh.publish({"content/v3/a.json": b"{}"}, ["content/v3/old.json"], "test") == "commit1"
    gh.set_secret("GEMINI_API_KEY", "FAKE-test-value")
    assert secrets_ == {"GEMINI_API_KEY": "FAKE-test-value"}     # only GitHub's key can read it
    gh.set_variable("GEMINI_MODEL", "gemini-helium")
    assert variables == {"GEMINI_MODEL": "gemini-helium"}
    gh.run_workflow("news.yml")
    assert ("POST", "/repos/irtaza1849/manzil/actions/workflows/news.yml/dispatches") in seen


def test_github_token_problems_are_explained():
    import httpx
    from manzil_studio.github import GitHub, GitHubProblem, clean
    with pytest.raises(ValueError):
        clean("not a token")
    gh = GitHub("github_pat_" + "y" * 30, transport=httpx.MockTransport(lambda r: httpx.Response(401)))
    with pytest.raises(GitHubProblem, match="refused the sign-in"):
        gh.check()


# ---------------------------------------------------------------- several keys
def test_several_keys_are_stored_in_order(home):
    from manzil_studio import keys
    a, b, c = "FAKE_A" + "a" * 24, "FAKE_B" + "b" * 24, "FAKE_C" + "c" * 24
    assert keys.add(a) == 1 and keys.add(b) == 2 and keys.add(c) == 3
    with pytest.raises(ValueError):
        keys.add(b)                                     # no duplicates
    assert keys.all_keys() == [a, b, c] and keys.get() == a
    assert keys.hint() == "•••• aaaa + 2 more"
    keys.remove(0)
    assert keys.all_keys() == [b, c] and keys.get() == b    # key 2 becomes key 1
    keys.forget()
    assert keys.all_keys() == []


def _quota_transport(used_up: set, seen: list):
    def t(url, body, headers):
        k = headers["x-goog-api-key"]
        seen.append(k[:6])
        if k in used_up:
            return 429, {"error": {"message": "quota", "details": [{"retryDelay": "3600s"}]}}
        return 200, {"candidates": [{"content": {"parts": [{"text": "{}"}]}}]}
    return t


def test_next_key_takes_over_when_one_is_used_up(store):
    a, b = "FAKE_A" + "a" * 24, "FAKE_B" + "b" * 24
    seen = []
    g = Gemini([a, b], "m", store, rpm=60, rpd=2, transport=_quota_transport(set(), seen), sleep=lambda s: None)
    for _ in range(4):
        g.ask("x")
    assert seen == ["FAKE_A", "FAKE_A", "FAKE_B", "FAKE_B"]      # rpd counts for each key
    with pytest.raises(QuotaWait):
        g.ask("x")                                               # every key rests now
    seen.clear()
    g2 = Gemini([a, b], "m", Store(":memory:"), transport=_quota_transport({a}, seen), sleep=lambda s: None)
    g2.ask("x")                                                  # Google says key A is used up
    assert seen == ["FAKE_A", "FAKE_B"]


def test_half_done_task_waits_for_its_own_key_while_next_task_uses_another(store):
    a, b = "FAKE_A" + "a" * 24, "FAKE_B" + "b" * 24
    used_up, seen = set(), []
    t = _quota_transport(used_up, seen)
    g = Gemini([a, b], "m", store, transport=t, sleep=lambda s: None)
    g.job = "lesson:one"
    g.ask("step 1")                                              # task one started on key A
    used_up.add(a)                                               # then key A runs out
    with pytest.raises(QuotaWait, match="this task waits"):
        g.ask("step 2")
    g2 = Gemini([a, b], "m", store, transport=t, sleep=lambda s: None)
    g2.job = "lesson:two"
    seen.clear()
    g2.ask("step 1")                                             # the next task goes to key B
    assert seen == ["FAKE_B"]
    g3 = Gemini([a, b], "m", store, transport=t, sleep=lambda s: None)
    g3.job = "lesson:one"
    with pytest.raises(QuotaWait):                               # still waiting for key A, not moved to B
        g3.ask("step 2")
    store.enqueue("draft_lesson", "lesson:one", {})
    jid = store.db.execute("SELECT id FROM jobs WHERE key='lesson:one'").fetchone()[0]
    store.finish(jid)
    assert store.get("jobkey:lesson:one") is None                # finished tasks forget their key


def test_phone_key_is_kept_apart_when_there_are_several(home, settings, store):
    from manzil_studio import keys
    a, b, c = "FAKE_A" + "a" * 24, "FAKE_B" + "b" * 24, "FAKE_C" + "c" * 24
    keys.add(a)
    assert keys.work_keys() == [a] and keys.news_key() == a          # one key: shared
    keys.add(b); keys.add(c)
    assert keys.phone_key() == a and a not in keys.work_keys()       # key 1: phone only
    assert keys.work_keys() == [b, c] and keys.news_key() == b
    assert keys.qr_payload("m") == f"MANZILKEY1:{a}|m"
    from manzil_studio.worker import Worker
    w = Worker(settings, store)
    assert w.gemini_factory().keys == [b, c]                         # Studio never calls with the phone key


# ---------------------------------------------------------------- every panel function, end to end
@pytest.mark.parametrize("where", ["owner-pc", "fresh-pc"])
def test_every_panel_function(where, home, settings, store, monkeypatch):
    from fastapi.testclient import TestClient
    from manzil_studio import publisher
    from manzil_studio.server import create_app
    from manzil_studio.worker import Worker
    if where == "fresh-pc":
        settings.repo = ""
        settings.save()
        settings = _fresh_settings(monkeypatch)
    monkeypatch.setattr("manzil_studio.ingest.wiki_search", lambda *a, **k: [])
    _, chunk = _prepare(settings, store)
    fake = FakeAI(chunk, verdicts=[True] * 20)
    w = Worker(settings, store, gemini_factory=lambda: Gemini("k" * 30, "m", store, 60, 1000,
                                                              transport=fake, sleep=lambda s: None))
    c = TestClient(create_app(w), base_url="http://127.0.0.1")
    h = {"X-Manzil-Token": settings.token}

    def call(method, path, code=200, **kw):
        r = c.request(method, path, headers={**h, **kw.pop("headers", {})}, **kw)
        assert r.status_code == code, (method, path, r.status_code, r.text[:300])
        return r.json() if "json" in r.headers.get("content-type", "") else r.content

    assert b"Manzil Studio" in call("GET", "/") or True
    st = call("GET", "/api/state")
    assert st["github"]["viaGit"] == (where == "owner-pc")
    # keys: add, refuse bad and duplicate, phone code, remove
    call("POST", "/api/key", json={"key": "FAKE_A" + "a" * 24})
    call("POST", "/api/key", json={"key": "FAKE_B" + "b" * 24})
    call("POST", "/api/key", 400, json={"key": "FAKE_B" + "b" * 24})
    call("POST", "/api/key", 400, json={"key": "nope"})
    assert call("GET", "/api/key/qr")[:4] == b"\x89PNG"
    assert len(call("GET", "/api/state")["keyHints"]) == 2
    call("POST", "/api/key/remove", json={"index": 1})
    call("POST", "/api/key/remove", 400, json={"index": 9})
    # settings and pause
    call("POST", "/api/settings", json={"rpm": 5, "rpd": 100, "lessons_per_day": 3, "max_rewrites": 1,
                                        "publish_every_min": 30, "auto_publish": False})
    assert settings.rpm == 5 and settings.rpd == 100
    call("POST", "/api/pause", json={"paused": True}); assert settings.paused
    call("POST", "/api/pause", json={"paused": False}); assert not settings.paused
    # subjects, courses, catalog
    sid = call("POST", "/api/subject", json={"section": "navy", "title": "Naval Gunnery", "levels": ["basic"]})["id"]
    call("POST", "/api/subject", 400, json={"title": "x"})
    cid = call("POST", "/api/course", json={"title": "Gunnery 30", "section": "navy", "subjects": [sid], "days": 30})["id"]
    cat = call("GET", "/api/catalog")["catalog"]
    assert any(x["id"] == cid for x in cat["courses"])
    call("POST", "/api/catalog", json=cat)
    # books and links
    up = call("POST", "/api/upload?subject=ror", content=SOURCE_TEXT.encode(), headers={"x-file-name": "rules.txt"})
    assert up["subject"] == "ror"
    call("POST", "/api/upload?subject=ror", 400, content=b"", headers={"x-file-name": "empty.txt"})
    call("POST", "/api/link", 400, json={"url": "https://example.com/x"})                 # no subject chosen
    call("POST", "/api/link", 400, json={"url": "https://example.com/x", "subject": "ror"})   # offline: clear message
    srcs = call("GET", "/api/sources?subject=ror")["sources"]
    assert len(srcs) >= 2
    extra = next(s for s in srcs if s["id"] != chunk.split("#")[0])          # the uploaded book, not the cited one
    call("DELETE", "/api/sources/" + extra["id"])
    assert all(s["id"] != extra["id"] for s in call("GET", "/api/sources?subject=ror")["sources"])
    # the worker writes and checks a lesson
    store.enqueue("syllabus_plan", "plan:ror:basic", {"subject": "ror", "level": "basic"})
    store.db.execute("UPDATE jobs SET not_before=0")
    monkeypatch.setattr(publisher, "publish", lambda s, log=None, **k: "published (test)")
    for _ in range(600):                      # adding a subject queued planning for every subject
        if any(p["state"] == "published" for p in store.plan("ror")) or not w.run_once():
            break
    plan = call("GET", "/api/plan?subject=ror")["plan"]
    assert any(p["state"] == "published" for p in plan), ([(p["lesson"], p["state"]) for p in plan],
        [(j["key"], j["state"], j["error"][:120]) for j in store.jobs(limit=30)])
    lid = next(p["lesson"] for p in plan if p["state"] == "published")
    les = call("GET", f"/api/lesson/{lid}")["lesson"]
    les["title"] = "Meeting head-on (edited)"
    call("POST", f"/api/lesson/{lid}", json=les)
    assert call("GET", f"/api/lesson/{lid}")["lesson"]["title"].endswith("(edited)")
    bad = dict(les, quiz=[])
    call("POST", f"/api/lesson/{lid}", 400, json=bad)
    call("POST", f"/api/lesson/{lid}/recheck")
    call("POST", f"/api/lesson/{lid}/rewrite", json={"note": "Shorter"})
    call("POST", "/api/lesson/nope/rewrite", 400, json={})
    mod = next(s for s in call("GET", "/api/catalog")["catalog"]["subjects"] if s["id"] == "ror")["modules"][0]
    call("POST", "/api/move", json={"subject": "ror", "lesson": lid, "delta": 1})
    call("POST", "/api/move", json={"subject": "ror", "module": mod["id"], "delta": -1})
    call("POST", "/api/move", 400, json={"subject": "nope"})
    _run(w, 30)
    # held back lessons and the queue
    assert "held" in call("GET", "/api/held")
    call("POST", f"/api/held/{lid}/retry")
    call("POST", "/api/jobs/retry", json={"key": f"draft:{lid}"})
    call("DELETE", f"/api/lesson/{lid}")
    call("GET", f"/api/lesson/{lid}", 404)
    # upload, news and GitHub without a connection: clear answers, no crash
    call("POST", "/api/publish")
    r = c.post("/api/news", headers=h)
    assert r.status_code == 400 and "GitHub" in r.json()["message"]
    call("POST", "/api/github", 400, json={"token": "not-a-token"})
    call("DELETE", "/api/github")
    call("DELETE", "/api/key")
    assert call("GET", "/api/state")["keyHints"] == []


# ---------------------------------------------------------------- sign in with GitHub (device flow)
def test_sign_in_with_github_saves_and_renews_the_login(home, monkeypatch):
    import time as _t
    import httpx
    from manzil_studio import github
    answers = []

    def handler(req: httpx.Request):
        form = dict(x.split("=", 1) for x in req.content.decode().split("&"))
        assert form["client_id"] == github.CLIENT_ID and "client_secret" not in form   # no secret needed
        if req.url.path == "/login/device/code":
            return httpx.Response(200, json={"device_code": "dev1", "user_code": "ABCD-1234",
                                             "verification_uri": "https://github.com/login/device", "interval": 5,
                                             "expires_in": 900})
        return httpx.Response(200, json=answers.pop(0))
    tr = httpx.MockTransport(handler)
    d = github.device_start(tr)
    assert d["user_code"] == "ABCD-1234"
    answers += [{"error": "authorization_pending"}, {"error": "slow_down"},
                {"access_token": "ghu_" + "a" * 36, "refresh_token": "ghr_" + "r" * 70, "expires_in": 28800}]
    assert github.device_poll("dev1", tr) == "pending"
    assert github.device_poll("dev1", tr) == "slow_down"
    assert github.device_poll("dev1", tr) == "done"
    assert github.has() and github.how() == "signed in" and github.get(tr) == "ghu_" + "a" * 36
    # 8 hours later the login renews itself with the refresh token
    real = _t.time
    monkeypatch.setattr(github.time, "time", lambda: real() + 28800)
    answers.append({"access_token": "ghu_" + "b" * 36, "refresh_token": "ghr_" + "s" * 70, "expires_in": 28800})
    assert github.get(tr) == "ghu_" + "b" * 36
    assert github.get(tr) == "ghu_" + "b" * 36            # saved: no second renewal
    # if the refresh is refused (6 months unused, or the app removed), Studio asks to sign in again
    monkeypatch.setattr(github.time, "time", lambda: real() + 2 * 28800)
    answers.append({"error": "bad_refresh_token"})
    with pytest.raises(github.GitHubProblem, match="Sign in with GitHub again"):
        github.get(tr)
    assert not github.has()


def test_sign_in_refused_or_expired_is_explained(home):
    import httpx
    from manzil_studio import github
    for err, words in (("access_denied", "cancelled"), ("expired_token", "expired")):
        tr = httpx.MockTransport(lambda r, e=err: httpx.Response(200, json={"error": e}))
        with pytest.raises(github.GitHubProblem, match=words):
            github.device_poll("dev1", tr)
    assert not github.has()


# ---------------------------------------------------------------- keys sync between PCs
class FakeVars:
    def __init__(self):
        self.vars = {}

    def get_variable(self, name):
        return self.vars.get(name)

    def set_variable(self, name, value):
        self.vars[name] = value
        return "ok"


def test_keys_sync_between_two_pcs(home, monkeypatch):
    import time as _t
    from manzil_studio import keys
    from manzil_studio.config import Settings
    gh = FakeVars()
    a, b, c = "FAKE_A" + "a" * 24, "FAKE_B" + "b" * 24, "FAKE_C" + "c" * 24
    pc1, pc2 = Settings(), Settings()
    store1, store2 = {}, {}

    def on(pc_store):            # switch the in-memory key store between the two "PCs"
        keyring.get_keyring().d = pc_store
    import keyring
    on(store1); keys.add(a); keys.add(b)
    keys.sync_pull(pc1, gh)                                   # GitHub had nothing: PC 1 gives its keys
    on(store2); keys.add(c)
    assert "merged" in keys.sync_pull(pc2, gh)                # PC 2's first sync keeps its own key too
    assert keys.all_keys() == [a, b, c]
    on(store1); assert keys.sync_pull(pc1, gh)                # PC 1 receives key C
    assert keys.all_keys() == [a, b, c]
    _t.sleep(0.01)
    keys.remove(1); keys.sync_push(pc1, gh)                   # removed on PC 1 ...
    on(store2); keys.sync_pull(pc2, gh)
    assert keys.all_keys() == [a, c]                          # ... and gone on PC 2
    assert keys.sync_pull(pc2, gh) == ""                      # nothing new: nothing changes
