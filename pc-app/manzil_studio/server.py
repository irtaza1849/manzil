"""Local control panel (FastAPI) on 127.0.0.1 only.

Every API call needs the X-Manzil-Token header (a random token kept in the
settings file), and the Host header must be this PC. A web page elsewhere can
therefore not drive the Studio or read the key.
"""
from __future__ import annotations

import json
import re
import threading
import time
from pathlib import Path

from fastapi import Body, FastAPI, HTTPException, Request
from fastapi.responses import HTMLResponse, JSONResponse, Response
from pydantic import ValidationError

from . import autostart, ingest, keys
from .config import APP_VERSION, home_dir
from .schemas import Catalog, Lesson
from .worker import Worker

PANEL = Path(__file__).with_name("panel.html")


def create_app(worker: Worker) -> FastAPI:
    app = FastAPI(title="Manzil Studio", docs_url=None, redoc_url=None, openapi_url=None)
    s, store, pipe = worker.s, worker.store, worker.pipeline
    lock = threading.Lock()

    @app.middleware("http")
    async def guard(request: Request, call_next):
        host = (request.headers.get("host") or "").split(":")[0]
        if host not in ("127.0.0.1", "localhost"):
            return JSONResponse({"error": "Not allowed"}, status_code=403)
        if request.url.path.startswith("/api/") and request.headers.get("x-manzil-token") != s.token:
            return JSONResponse({"error": "Open the panel from the Manzil Studio tray icon."}, status_code=401)
        resp = await call_next(request)
        resp.headers["Cache-Control"] = "no-store"
        resp.headers["X-Frame-Options"] = "DENY"
        return resp

    def ok(msg: str = "Done", **extra):
        return {"ok": True, "message": msg, **extra}

    def bad(msg: str, code: int = 400):
        raise HTTPException(code, msg)

    @app.exception_handler(HTTPException)
    async def _http(_, e: HTTPException):
        return JSONResponse({"ok": False, "message": e.detail}, status_code=e.status_code)

    @app.exception_handler(Exception)
    async def _any(_, e: Exception):
        return JSONResponse({"ok": False, "message": f"{type(e).__name__}: {e}"}, status_code=500)

    # ---------------------------------------------------------------- panel
    @app.get("/", response_class=HTMLResponse)
    def panel():
        return HTMLResponse(PANEL.read_text("utf-8").replace("{{VERSION}}", APP_VERSION),
                            headers={"Cache-Control": "no-store"})      # after an update, never show an old panel

    @app.get("/api/state")
    def state():
        snap = worker.snapshot()
        snap["log"] = store.recent_log(60)
        snap["jobs"] = store.jobs(limit=60)
        for j in snap["jobs"]:
            j.pop("payload", None)
            j.pop("checkpoint", None)
        snap["autostart"] = autostart.is_on()
        from . import github
        from .publisher import _load_pending
        pend = _load_pending()
        snap["github"] = {"connected": github.has(), "how": github.how(), "signin": dict(signin), "viaGit": s.uses_project,
                          "where": str(s.content_dir), "waiting": len(pend["changed"]) + len(pend["removed"]),
                          "newTokenUrl": github.NEW_TOKEN_URL}
        snap["settings"] = {k: getattr(s, k) for k in ("model", "rpm", "rpd", "auto_publish", "publish_every_min",
                                                       "max_rewrites", "lessons_per_day", "repo")}
        return snap

    # ---------------------------------------------------------------- catalog
    @app.get("/api/catalog")
    def catalog():
        cat = pipe.catalog()
        plan = store.plan()
        counts: dict[str, dict] = {}
        for r in plan:
            c = counts.setdefault(r["subject"], {})
            c[r["state"]] = c.get(r["state"], 0) + 1
        return {"catalog": cat, "planCounts": counts}

    @app.post("/api/catalog")
    def save_catalog(cat: dict = Body(...)):
        try:
            Catalog.model_validate(cat)
        except ValidationError as e:
            bad("Catalog not saved: " + "; ".join(er["msg"] for er in e.errors()[:5]))
        with lock:
            pipe.save_catalog(cat)
            pipe.schedule_all()
            pipe.schedule_release()
        worker.poke()
        return ok("Saved. Phones get it with the next upload.")

    @app.post("/api/subject")
    def add_subject(d: dict = Body(...)):
        title = str(d.get("title", "")).strip()
        if len(title) < 2:
            bad("Give the subject a name.")
        levels = [l for l in d.get("levels", ["basic", "intermediate"]) if l in ("basic", "intermediate", "advanced")]
        with lock:
            sid = pipe.add_subject(d.get("section", "css"), title, levels or ["basic"], d.get("summary", ""),
                                   d.get("urdu", ""), int(d.get("priority", 4)), d.get("group", ""))
        worker.poke()
        return ok(f"Subject '{title}' added. The Studio will plan and write it now.", id=sid)

    @app.post("/api/course")
    def add_course(d: dict = Body(...)):
        from .catalog import slug
        cat = pipe.catalog()
        cid = slug(d.get("title", "course"))[:40] or "course"
        taken = {x["id"] for x in cat["subjects"] + cat["sections"] + cat["courses"]}
        base, i = cid, 2
        while cid in taken:
            cid, i = f"{base}-{i}", i + 1
        course = {"id": cid, "section": d.get("section", "css"), "title": d.get("title", "Course"),
                  "subtitle": d.get("subtitle", ""), "kind": d.get("kind", "fixed"), "subjects": d.get("subjects", []),
                  "levels": d.get("levels", []), "days": int(d.get("days", 30)), "lessonsPerDay": int(d.get("lessonsPerDay", 2)),
                  "plan": d.get("plan") or {"lessons": 20, "revision": 10, "games": 10, "news": 0},
                  "writingEvery": int(d.get("writingEvery", 0)), "order": len(cat["courses"]) + 1}
        cat["courses"].append(course)
        try:
            with lock:
                pipe.save_catalog(cat)
                pipe.schedule_release()
        except ValidationError as e:
            bad("Course not saved: " + "; ".join(er["msg"] for er in e.errors()[:5]))
        return ok(f"Course '{course['title']}' added.", id=cid)

    # ---------------------------------------------------------------- sources and books
    @app.get("/api/sources")
    def sources(subject: str | None = None):
        return {"sources": store.sources(subject)}

    @app.post("/api/upload")
    async def upload(request: Request, subject: str = "", newSubject: int = 0, section: str = "css"):
        name = re.sub(r"[^\w.\- ]", "_", request.headers.get("x-file-name", "book.pdf"))[:120]
        data = await request.body()
        if not data:
            bad("The file was empty.")
        if len(data) > 60_000_000:
            bad("Files up to 60 MB, please.")
        books = home_dir() / "books"
        books.mkdir(exist_ok=True)
        path = books / name
        path.write_bytes(data)
        try:
            with lock:
                sid = pipe.add_book(str(path), None if newSubject else (subject or None), section)
        except ingest.IngestError as e:
            bad(str(e))
        worker.poke()
        return ok(f"'{name}' added. Lessons will be planned from it.", subject=sid)

    @app.post("/api/link")
    def link(d: dict = Body(...)):
        url = str(d.get("url", "")).strip()
        try:
            with lock:
                if d.get("newSubject"):
                    sid = pipe.add_book(url, None, d.get("section", "css"))
                else:
                    if not d.get("subject"):
                        bad("Choose a subject for this link.")
                    sid = pipe.add_book(url, d["subject"])
        except ingest.IngestError as e:
            bad(str(e))
        worker.poke()
        return ok("Link read and added. Lessons will use it.", subject=sid)

    @app.delete("/api/sources/{sid:path}")
    def remove_source(sid: str):
        store.remove_source(sid)
        return ok("Source removed.")

    # ---------------------------------------------------------------- lessons
    @app.get("/api/plan")
    def plan(subject: str):
        return {"plan": store.plan(subject)}

    @app.get("/api/lesson/{lid}")
    def lesson(lid: str):
        f = pipe.v3 / "lessons" / f"{lid}.json"
        if not f.is_file():
            q = home_dir() / "quarantine" / f"{lid}.json"
            if q.is_file():
                return {"lesson": json.loads(q.read_text("utf-8"))["lesson"], "held": True}
            bad("Lesson not written yet.", 404)
        return {"lesson": json.loads(f.read_text("utf-8")), "held": False}

    @app.post("/api/lesson/{lid}")
    def save_lesson(lid: str, d: dict = Body(...)):
        d["id"] = lid
        try:
            Lesson.model_validate(d)
        except ValidationError as e:
            bad("Not saved: " + "; ".join(f"{'.'.join(map(str, er['loc']))}: {er['msg']}" for er in e.errors()[:6]))
        with lock:
            pipe.publish_lesson(d)
        (home_dir() / "quarantine" / f"{lid}.json").unlink(missing_ok=True)
        return ok("Lesson saved. It goes to phones with the next upload.")

    @app.delete("/api/lesson/{lid}")
    def delete_lesson(lid: str):
        with lock:
            cat = pipe.catalog()
            for sub in cat["subjects"]:
                for m in sub.get("modules", []):
                    if lid in m["lessons"]:
                        m["lessons"].remove(lid)
                sub["modules"] = [m for m in sub.get("modules", []) if m["lessons"]]
            pipe.save_catalog(cat)
            (pipe.v3 / "lessons" / f"{lid}.json").unlink(missing_ok=True)
            store.set_plan_state(lid, "deleted")
            pipe.schedule_release()
        return ok("Lesson removed. Learners keep their progress and notes.")

    @app.post("/api/lesson/{lid}/rewrite")
    def rewrite(lid: str, d: dict = Body(default={})):
        if not store.plan_row(lid):
            bad("This lesson is not in the Studio's plan, so edit it by hand instead.")
        fixes = [x for x in [str(d.get("note", "")).strip()] if x]
        store.enqueue("draft_lesson", f"draft:{lid}", {"lesson": lid, "round": 0, "fixes": fixes}, priority=1,
                      replace_done=True)
        store.set_plan_state(lid, "rewriting")
        worker.poke()
        return ok("The lesson will be written again and checked.")

    @app.post("/api/lesson/{lid}/recheck")
    def recheck(lid: str):
        f = pipe.v3 / "lessons" / f"{lid}.json"
        row = store.plan_row(lid)
        if not f.is_file() or not row:
            bad("Only Studio-made lessons can be re-checked.")
        les = json.loads(f.read_text("utf-8"))
        chunks = [s["id"] for s in les["sources"] if store.chunk(s["id"])]
        if not chunks:
            bad("The sources of this lesson are no longer on this PC.")
        store.enqueue("critic_verify", f"critic:{lid}:recheck", {"lesson": lid, "round": 0, "draft": les,
                                                                "chunks": chunks}, priority=1, replace_done=True)
        worker.poke()
        return ok("The checker will look at this lesson again.")

    @app.post("/api/move")
    def move(d: dict = Body(...)):
        delta = -1 if int(d.get("delta", 1)) < 0 else 1
        with lock:
            cat = pipe.catalog()
            sub = next((x for x in cat["subjects"] if x["id"] == d.get("subject")), None)
            if sub is None:
                bad("Unknown subject.")
            mods = sub.get("modules", [])
            if d.get("lesson"):
                for m in mods:
                    if d["lesson"] in m["lessons"]:
                        i = m["lessons"].index(d["lesson"])
                        j = i + delta
                        if 0 <= j < len(m["lessons"]):
                            m["lessons"][i], m["lessons"][j] = m["lessons"][j], m["lessons"][i]
            else:
                i = next((k for k, m in enumerate(mods) if m["id"] == d.get("module")), None)
                if i is not None and 0 <= i + delta < len(mods):
                    mods[i], mods[i + delta] = mods[i + delta], mods[i]
            pipe.save_catalog(cat)
            pipe.schedule_release()
        return ok("Moved.")

    @app.get("/api/held")
    def held():
        q = home_dir() / "quarantine"
        out = []
        for f in sorted(q.glob("*.json")) if q.is_dir() else []:
            d = json.loads(f.read_text("utf-8"))
            out.append({"id": f.stem, "title": d["lesson"].get("title", f.stem), "problems": d["problems"][:8]})
        return {"held": out}

    @app.post("/api/held/{lid}/retry")
    def held_retry(lid: str):
        (home_dir() / "quarantine" / f"{lid}.json").unlink(missing_ok=True)
        return rewrite(lid, {})

    # ---------------------------------------------------------------- jobs and control
    @app.post("/api/jobs/retry")
    def job_retry(d: dict = Body(...)):
        store.requeue(d["key"])
        worker.poke()
        return ok("Queued again.")

    @app.post("/api/pause")
    def pause(d: dict = Body(...)):
        s.paused = bool(d.get("paused"))
        s.save()
        worker.poke()
        return ok("Paused." if s.paused else "Running.")

    @app.post("/api/publish")
    def publish_now():
        store.enqueue("pack_release", "release", {}, priority=0, replace_done=True)
        store.db.execute("UPDATE jobs SET not_before=0, priority=0 WHERE key='release' AND state='queued'")
        worker.poke()
        return ok("Upload starts in a moment.")

    @app.post("/api/news")
    def news_now():
        try:
            return ok(keys.start_news())
        except RuntimeError as e:
            bad(str(e))

    # ---------------------------------------------------------------- GitHub connection
    @app.post("/api/github")
    def save_github(d: dict = Body(...)):
        from . import github
        try:
            token = github.clean(str(d.get("token", "")))
            msg = github.GitHub(token).check()
        except (ValueError, RuntimeError) as e:
            bad(str(e))
        github.save(token)
        return ok(" ".join([msg] + _after_connect()[1:]))

    signin: dict = {"state": "idle"}

    def _after_connect() -> list:
        from . import github
        msgs = [github.GitHub().check()]
        try:
            m = keys.sync_pull(s)
            if m:
                msgs.append(m)
        except RuntimeError as e:
            msgs.append(f"Keys not synced: {e}")
        if keys.has():                                  # the news job needs the Gemini key too
            try:
                msgs.append(keys.push_to_github())
            except RuntimeError as e:
                msgs.append(f"Secret not updated: {e}")
        store.enqueue("pack_release", "release", {}, priority=0, replace_done=True)
        worker.poke()
        return msgs

    @app.post("/api/github/signin")
    def github_signin():
        from . import github
        if signin.get("state") == "waiting":
            return ok("Waiting for you on GitHub.", **{k: signin[k] for k in ("code", "url")})
        try:
            d = github.device_start()
        except RuntimeError as e:
            bad(str(e))
        signin.clear()
        signin.update(state="waiting", code=d["user_code"], url=d.get("verification_uri", "https://github.com/login/device"),
                      message="Enter the code on GitHub and press Authorize.")
        deadline = time.time() + float(d.get("expires_in", 900))

        def wait():
            interval = float(d.get("interval", 5))
            while time.time() < deadline and signin.get("state") == "waiting":
                time.sleep(interval)
                try:
                    r = github.device_poll(d["device_code"])
                except RuntimeError as e:
                    signin.update(state="error", message=str(e))
                    return
                if r == "slow_down":
                    interval += 5
                elif r == "done":
                    try:
                        msg = " ".join(_after_connect())
                        signin.update(state="done", message=msg)
                        store.note("Signed in to GitHub. " + msg)
                    except RuntimeError as e:
                        signin.update(state="error", message=f"Signed in, but: {e}")
                    return
            if signin.get("state") == "waiting":
                signin.update(state="error", message="The code expired. Press Sign in with GitHub again.")
        threading.Thread(target=wait, name="github-signin", daemon=True).start()
        return ok("Enter the code on GitHub.", code=signin["code"], url=signin["url"])

    @app.delete("/api/github")
    def forget_github():
        from . import github
        github.forget()
        signin.clear(); signin["state"] = "idle"
        return ok("Signed out of GitHub on this PC.")

    # ---------------------------------------------------------------- key and settings
    def _first_key_to_github(msgs: list) -> None:
        if not keys.has():
            return
        try:
            msgs.append(keys.push_to_github())
        except RuntimeError as e:
            msgs.append(f"GitHub not updated: {e}")

    def _wake_waiting_jobs() -> None:      # a new key can take over work that waited for the limit
        store.db.execute("UPDATE jobs SET not_before=0 WHERE state='queued' AND error LIKE '%limit%'")
        worker.poke()

    def _sync(push: bool, msgs: list) -> None:
        try:
            m = keys.sync_push(s) if push else keys.sync_pull(s)
            if m:
                msgs.append(m)
        except RuntimeError as e:
            msgs.append(f"Keys not synced: {e}")

    @app.post("/api/keys/sync")
    def sync_keys():
        msgs = []
        _sync(False, msgs)
        worker.poke()
        return ok(" ".join(msgs) or "Keys are the same on every PC.", hint=keys.hint())

    @app.post("/api/key")
    def add_key(d: dict = Body(...)):
        _sync(False, [])                          # take the other PCs' keys first, then add
        try:
            n = keys.add(str(d.get("key", "")))
        except ValueError as e:
            bad(str(e))
        msgs = ["Key saved on this PC." if n == 1 else
                "Key 2 saved. Key 1 is now kept for the phone only; Studio and the news job use key 2."
                if n == 2 else f"Key {n} saved. Studio uses the next key when one reaches its daily limit."]
        if n <= 2:                               # the news job's key changes when key 1 or 2 arrives
            _first_key_to_github(msgs)
        _sync(True, msgs)
        _wake_waiting_jobs()
        return ok(" ".join(msgs), hint=keys.hint())

    @app.post("/api/key/remove")
    def remove_key(d: dict = Body(...)):
        try:
            i = int(d.get("index", -1))
            keys.remove(i)
        except (ValueError, TypeError) as e:
            bad(str(e))
        msgs = ["Key removed."]
        if i <= 1:                               # the phone or news key may have changed
            _first_key_to_github(msgs)
        _sync(True, msgs)
        return ok(" ".join(msgs), hint=keys.hint())

    @app.delete("/api/key")
    def forget_key():
        keys.forget()
        msgs = ["All keys removed."]
        _sync(True, msgs)
        return ok(" ".join(msgs))

    @app.get("/api/key/qr")
    def key_qr():
        try:
            return Response(keys.qr_png(s.model), media_type="image/png")
        except RuntimeError as e:
            bad(str(e))

    @app.post("/api/settings")
    def save_settings(d: dict = Body(...)):
        msgs = []
        for k, cast in (("model", str), ("rpm", int), ("rpd", int), ("auto_publish", bool),
                        ("publish_every_min", int), ("max_rewrites", int), ("lessons_per_day", int)):
            if k in d:
                setattr(s, k, cast(d[k]))
        s.rpm, s.rpd = max(1, min(s.rpm, 60)), max(1, min(s.rpd, 5000))
        s.max_rewrites = max(0, min(s.max_rewrites, 5))
        s.save()
        if "model" in d:
            try:
                msgs.append(keys.push_model_to_github(s.model))
            except RuntimeError as e:
                msgs.append(f"GitHub model not updated: {e}")
        if "autostart" in d:
            autostart.set_on(bool(d["autostart"]))
        return ok("Settings saved. " + " ".join(msgs))

    return app
