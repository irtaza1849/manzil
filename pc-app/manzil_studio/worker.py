"""Background worker: takes jobs one at a time and reports a status.

Statuses: Idle, Generating, Verifying, Rate-Limited, Publishing, Paused, Error.
"""
from __future__ import annotations

import threading
import time
import traceback

from . import keys
from .config import Settings, home_dir
from .gemini import Gemini, GeminiError, KeyProblem, QuotaWait
from .pipeline import Pipeline, _Fail, _Later
from .store import Store

KIND_STATUS = {"source_fetch": "Generating", "syllabus_plan": "Generating", "draft_lesson": "Generating",
               "critic_verify": "Verifying", "media_build": "Generating", "pack_release": "Publishing"}
MAX_ATTEMPTS = 5


class Worker:
    def __init__(self, settings: Settings | None = None, store: Store | None = None, gemini_factory=None):
        self.s = settings or Settings.load()
        self.store = store or Store(home_dir() / "studio.db")
        self.gemini_factory = gemini_factory or (lambda: Gemini(keys.work_keys(), self.s.model, self.store,
                                                                self.s.rpm, self.s.rpd))
        self.status, self.detail = "Idle", ""
        self.current: dict | None = None
        self._stop = threading.Event()
        self._wake = threading.Event()
        self.thread: threading.Thread | None = None
        self.listeners: list = []
        recovered = self.store.recover()
        if recovered:
            self.store.note(f"Resumed {recovered} unfinished job(s) after a restart.")
        self.pipeline = Pipeline(self.s, self.store, self.gemini_factory())

    def set_status(self, status: str, detail: str = "") -> None:
        if (status, detail) != (self.status, self.detail):
            self.status, self.detail = status, detail
            for fn in list(self.listeners):
                try:
                    fn(status, detail)
                except Exception:  # noqa: BLE001
                    pass

    def start(self) -> None:
        if self.thread and self.thread.is_alive():
            return
        self._stop.clear()
        self.pipeline.schedule_all()
        self.thread = threading.Thread(target=self._loop, name="studio-worker", daemon=True)
        self.thread.start()

    def stop(self) -> None:
        self._stop.set()
        self._wake.set()
        if self.thread:
            self.thread.join(timeout=10)

    def poke(self) -> None:
        self._wake.set()

    def _sync_keys(self) -> None:
        """Every 10 minutes: take keys added or removed on another PC."""
        if time.time() - getattr(self, "_keys_checked", 0) < 600:
            return
        self._keys_checked = time.time()
        try:
            m = keys.sync_pull(self.s)
            if m:
                self.store.note(m)
        except Exception as e:  # noqa: BLE001 - offline or not signed in: try again later
            self.store.note(f"Keys not synced: {e}", "warn")

    def _loop(self) -> None:
        while not self._stop.is_set():
            self._sync_keys()
            if self.s.paused:
                self.set_status("Paused")
                self._sleep(5)
                continue
            if not self.run_once():
                self._sleep(15)

    def _sleep(self, sec: float) -> None:
        self._wake.wait(sec)
        self._wake.clear()

    def run_once(self) -> bool:
        """Runs one job. Returns False when there was nothing ready."""
        job = self.store.claim()
        if job is None:
            if self.status not in ("Error", "Rate-Limited") or not self.store.counts().get("queued"):
                self.set_status("Idle")
            return False
        self.current = job
        self.set_status(KIND_STATUS[job["kind"]], job["key"])
        self.pipeline.ai = self.gemini_factory()          # picks up a new key or model at once
        self.pipeline.ai.job = job["key"]                 # a half-done task stays with its key
        try:
            self.pipeline.handle(job)
            self.store.finish(job["id"])
        except QuotaWait as e:
            self.store.retry_later(job["id"], e.seconds, str(e), count_attempt=False)
            self.set_status("Rate-Limited", f"{e}. Next try in {int(e.seconds // 60) + 1} min.")
        except _Later as e:
            self.store.retry_later(job["id"], e.seconds, str(e), count_attempt=False)
        except KeyProblem as e:
            self.store.retry_later(job["id"], 900, str(e), count_attempt=False)
            self.set_status("Error", str(e))
            self.store.note(str(e), "error")
        except _Fail as e:
            self.store.finish(job["id"], "failed", str(e))
            self.store.note(f"{job['key']}: {e}", "warn")
        except (GeminiError, Exception) as e:  # noqa: BLE001 - any failure is retried, then parked
            err = f"{type(e).__name__}: {e}"
            if job["attempts"] >= MAX_ATTEMPTS:
                self.store.finish(job["id"], "failed", err)
                self.store.note(f"{job['key']} stopped after {MAX_ATTEMPTS} tries: {err}", "error")
            else:
                self.store.retry_later(job["id"], 60 * 2 ** job["attempts"], err)
                self.store.note(f"{job['key']} will retry: {err}", "warn")
            if not isinstance(e, GeminiError):
                (home_dir() / "last-error.txt").write_text(traceback.format_exc(), "utf-8")
        finally:
            self.current = None
        return True

    def snapshot(self) -> dict:
        paused = self.s.paused and self.current is None
        return {"status": "Paused" if paused else self.status,
                "detail": "Paused. Press Resume to continue." if paused else self.detail, "counts": self.store.counts(),
                "callsToday": self.store.calls_since(86400), "rpd": self.s.rpd * max(1, len(keys.work_keys())),
                "keyHints": keys.hints(), "rpm": self.s.rpm,
                "paused": self.s.paused, "key": keys.hint(), "model": self.s.model,
                "time": time.time()}
