"""One SQLite file holds the job queue, quota log, sources and lesson plan.

Jobs survive a crash or power cut: anything left 'running' goes back to
'queued' when the Studio starts, and each job's partial result is saved, so
work resumes at the exact unfinished item.
"""
from __future__ import annotations

import json
import sqlite3
import threading
import time
from pathlib import Path
from typing import Any, Iterable

JOB_KINDS = ("source_fetch", "syllabus_plan", "draft_lesson", "critic_verify", "media_build", "pack_release")
SCHEMA = """
PRAGMA journal_mode=WAL;
CREATE TABLE IF NOT EXISTS jobs(
  id INTEGER PRIMARY KEY, kind TEXT NOT NULL, key TEXT NOT NULL UNIQUE,
  payload TEXT NOT NULL DEFAULT '{}', state TEXT NOT NULL DEFAULT 'queued',
  priority INTEGER NOT NULL DEFAULT 5, attempts INTEGER NOT NULL DEFAULT 0,
  not_before REAL NOT NULL DEFAULT 0, checkpoint TEXT NOT NULL DEFAULT '{}',
  error TEXT NOT NULL DEFAULT '', created REAL NOT NULL, updated REAL NOT NULL);
CREATE INDEX IF NOT EXISTS jobs_pick ON jobs(state, not_before, priority);
CREATE TABLE IF NOT EXISTS calls(ts REAL NOT NULL);
CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS sources(
  id TEXT PRIMARY KEY, subject TEXT NOT NULL DEFAULT '', kind TEXT NOT NULL,
  title TEXT NOT NULL, url TEXT NOT NULL DEFAULT '', added REAL NOT NULL);
CREATE TABLE IF NOT EXISTS chunks(
  id TEXT PRIMARY KEY, source TEXT NOT NULL, idx INTEGER NOT NULL, text TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS chunks_src ON chunks(source);
CREATE TABLE IF NOT EXISTS plan(
  lesson TEXT PRIMARY KEY, subject TEXT NOT NULL, module TEXT NOT NULL,
  module_title TEXT NOT NULL, level TEXT NOT NULL, title TEXT NOT NULL,
  brief TEXT NOT NULL DEFAULT '', ord INTEGER NOT NULL,
  state TEXT NOT NULL DEFAULT 'planned');
CREATE TABLE IF NOT EXISTS log(ts REAL NOT NULL, level TEXT NOT NULL, msg TEXT NOT NULL);
"""


class Store:
    def __init__(self, path: Path | str):
        self.path = str(path)
        self._lock = threading.RLock()
        self.db = sqlite3.connect(self.path, check_same_thread=False, isolation_level=None, timeout=30)
        self.db.row_factory = sqlite3.Row
        self.db.executescript(SCHEMA)
        if "who" not in [r[1] for r in self.db.execute("PRAGMA table_info(calls)")]:
            self.db.execute("ALTER TABLE calls ADD COLUMN who TEXT NOT NULL DEFAULT ''")   # which key (a short hash)
        self._fts = self._try_fts()

    def _try_fts(self) -> bool:
        try:
            self.db.execute("CREATE VIRTUAL TABLE IF NOT EXISTS chunks_fts USING fts5(text, chunk UNINDEXED, source UNINDEXED)")
            return True
        except sqlite3.OperationalError:
            return False

    def close(self) -> None:
        self.db.close()

    def tx(self):
        return _Tx(self)

    # ------------------------------------------------------------ kv / log
    def get(self, k: str, default: Any = None) -> Any:
        r = self.db.execute("SELECT v FROM kv WHERE k=?", (k,)).fetchone()
        return json.loads(r["v"]) if r else default

    def put(self, k: str, v: Any) -> None:
        with self._lock:
            self.db.execute("INSERT INTO kv(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", (k, json.dumps(v)))

    def note(self, msg: str, level: str = "info") -> None:
        with self._lock:
            self.db.execute("INSERT INTO log VALUES(?,?,?)", (time.time(), level, msg[:2000]))
            self.db.execute("DELETE FROM log WHERE ts < ?", (time.time() - 14 * 86400,))

    def recent_log(self, n: int = 80) -> list[dict]:
        rows = self.db.execute("SELECT * FROM log ORDER BY ts DESC LIMIT ?", (n,)).fetchall()
        return [dict(r) for r in rows]

    # ------------------------------------------------------------ jobs
    def enqueue(self, kind: str, key: str, payload: dict | None = None, priority: int = 5,
                delay: float = 0, replace_done: bool = False) -> bool:
        """Adds a job unless one with the same key exists. Returns True if added."""
        if kind not in JOB_KINDS:
            raise ValueError(f"unknown job kind {kind}")
        now = time.time()
        with self._lock:
            row = self.db.execute("SELECT state FROM jobs WHERE key=?", (key,)).fetchone()
            if row:
                if replace_done and row["state"] in ("done", "failed", "quarantined"):
                    self.db.execute("UPDATE jobs SET state='queued', payload=?, attempts=0, error='', checkpoint='{}', "
                                    "not_before=?, priority=?, updated=? WHERE key=?",
                                    (json.dumps(payload or {}), now + delay, priority, now, key))
                    return True
                return False
            self.db.execute("INSERT INTO jobs(kind,key,payload,priority,not_before,created,updated) VALUES(?,?,?,?,?,?,?)",
                            (kind, key, json.dumps(payload or {}), priority, now + delay, now, now))
            return True

    def claim(self) -> dict | None:
        """Takes the most important ready job and marks it running."""
        now = time.time()
        with self._lock:
            row = self.db.execute("SELECT * FROM jobs WHERE state='queued' AND not_before<=? "
                                  "ORDER BY priority, not_before, id LIMIT 1", (now,)).fetchone()
            if not row:
                return None
            self.db.execute("UPDATE jobs SET state='running', attempts=attempts+1, updated=? WHERE id=?", (now, row["id"]))
            job = dict(row)
            job["attempts"] += 1
            job["payload"] = json.loads(job["payload"])
            job["checkpoint"] = json.loads(job["checkpoint"])
            return job

    def checkpoint(self, job_id: int, data: dict) -> None:
        with self._lock:
            self.db.execute("UPDATE jobs SET checkpoint=?, updated=? WHERE id=?", (json.dumps(data), time.time(), job_id))

    def finish(self, job_id: int, state: str = "done", error: str = "") -> None:
        assert state in ("done", "failed", "quarantined")
        with self._lock:
            self.db.execute("UPDATE jobs SET state=?, error=?, updated=? WHERE id=?", (state, error[:2000], time.time(), job_id))
            self.db.execute("DELETE FROM kv WHERE k = 'jobkey:' || (SELECT key FROM jobs WHERE id=?)", (job_id,))

    def retry_later(self, job_id: int, delay: float, error: str = "", count_attempt: bool = True) -> None:
        with self._lock:
            extra = "" if count_attempt else ", attempts=attempts-1"
            self.db.execute(f"UPDATE jobs SET state='queued', not_before=?, error=?, updated=?{extra} WHERE id=?",
                            (time.time() + delay, error[:2000], time.time(), job_id))

    def recover(self) -> int:
        """After a crash: running jobs go back to the queue, keeping their checkpoint."""
        with self._lock:
            cur = self.db.execute("UPDATE jobs SET state='queued', attempts=MAX(attempts-1,0), updated=? WHERE state='running'",
                                  (time.time(),))
            return cur.rowcount

    def job(self, key: str) -> dict | None:
        r = self.db.execute("SELECT * FROM jobs WHERE key=?", (key,)).fetchone()
        return dict(r) if r else None

    def jobs(self, states: Iterable[str] = ("queued", "running", "failed", "quarantined"), limit: int = 200) -> list[dict]:
        st = list(states)
        q = f"SELECT * FROM jobs WHERE state IN ({','.join('?' * len(st))}) ORDER BY updated DESC LIMIT ?"
        return [dict(r) for r in self.db.execute(q, (*st, limit)).fetchall()]

    def counts(self) -> dict:
        rows = self.db.execute("SELECT state, COUNT(*) n FROM jobs GROUP BY state").fetchall()
        return {r["state"]: r["n"] for r in rows}

    def requeue(self, key: str) -> bool:
        with self._lock:
            cur = self.db.execute("UPDATE jobs SET state='queued', attempts=0, not_before=0, error='', updated=? "
                                  "WHERE key=? AND state IN ('failed','quarantined','done')", (time.time(), key))
            return cur.rowcount > 0

    def delete_job(self, key: str) -> None:
        with self._lock:
            self.db.execute("DELETE FROM jobs WHERE key=? AND state!='running'", (key,))

    # ------------------------------------------------------------ quota
    def record_call(self, who: str = "") -> None:
        with self._lock:
            now = time.time()
            self.db.execute("INSERT INTO calls(ts, who) VALUES(?, ?)", (now, who))
            self.db.execute("DELETE FROM calls WHERE ts < ?", (now - 2 * 86400,))

    def calls_since(self, seconds: float, who: str | None = None) -> int:
        q, a = "SELECT COUNT(*) FROM calls WHERE ts >= ?", [time.time() - seconds]
        if who is not None:
            q, a = q + " AND who = ?", a + [who]
        return self.db.execute(q, a).fetchone()[0]

    def oldest_call_since(self, seconds: float, who: str | None = None) -> float | None:
        q, a = "SELECT MIN(ts) FROM calls WHERE ts >= ?", [time.time() - seconds]
        if who is not None:
            q, a = q + " AND who = ?", a + [who]
        return self.db.execute(q, a).fetchone()[0]

    # ------------------------------------------------------------ sources
    def add_source(self, sid: str, kind: str, title: str, url: str, subject: str, chunks: list[str]) -> int:
        with self._lock, self.tx():
            self.db.execute("DELETE FROM chunks WHERE source=?", (sid,))
            if self._fts:
                self.db.execute("DELETE FROM chunks_fts WHERE source=?", (sid,))
            self.db.execute("INSERT INTO sources(id,subject,kind,title,url,added) VALUES(?,?,?,?,?,?) "
                            "ON CONFLICT(id) DO UPDATE SET subject=excluded.subject, kind=excluded.kind, "
                            "title=excluded.title, url=excluded.url, added=excluded.added",
                            (sid, subject, kind, title, url, time.time()))
            for i, text in enumerate(chunks):
                cid = f"{sid}#{i}"
                self.db.execute("INSERT INTO chunks VALUES(?,?,?,?)", (cid, sid, i, text))
                if self._fts:
                    self.db.execute("INSERT INTO chunks_fts(text, chunk, source) VALUES(?,?,?)", (text, cid, sid))
        return len(chunks)

    def sources(self, subject: str | None = None) -> list[dict]:
        if subject is None:
            rows = self.db.execute("SELECT s.*, (SELECT COUNT(*) FROM chunks c WHERE c.source=s.id) n FROM sources s ORDER BY added DESC")
        else:
            rows = self.db.execute("SELECT s.*, (SELECT COUNT(*) FROM chunks c WHERE c.source=s.id) n FROM sources s "
                                   "WHERE subject=? OR subject='' ORDER BY added DESC", (subject,))
        return [dict(r) for r in rows.fetchall()]

    def remove_source(self, sid: str) -> None:
        with self._lock, self.tx():
            self.db.execute("DELETE FROM chunks WHERE source=?", (sid,))
            if self._fts:
                self.db.execute("DELETE FROM chunks_fts WHERE source=?", (sid,))
            self.db.execute("DELETE FROM sources WHERE id=?", (sid,))

    def chunk(self, cid: str) -> dict | None:
        r = self.db.execute("SELECT c.*, s.title, s.url FROM chunks c JOIN sources s ON s.id=c.source WHERE c.id=?", (cid,)).fetchone()
        return dict(r) if r else None

    def search(self, query: str, subject: str, limit: int = 8) -> list[dict]:
        """Best-matching chunks for a subject (and subject-free manual sources)."""
        words = [w for w in "".join(ch if ch.isalnum() else " " for ch in query.lower()).split() if len(w) > 2][:12]
        allowed = {s["id"] for s in self.sources(subject)}
        if not allowed:
            return []
        out: list[dict] = []
        if self._fts and words:
            q = " OR ".join(f'"{w}"' for w in words)
            rows = self.db.execute("SELECT chunk, source, bm25(chunks_fts) r FROM chunks_fts WHERE chunks_fts MATCH ? "
                                   "ORDER BY r LIMIT ?", (q, limit * 6)).fetchall()
            for r in rows:
                if r["source"] in allowed:
                    c = self.chunk(r["chunk"])
                    if c:
                        out.append(c)
                if len(out) >= limit:
                    break
        if not out:   # no FTS, or no match: first chunks of the subject's sources
            marks = ",".join("?" * len(allowed))
            rows = self.db.execute(f"SELECT id FROM chunks WHERE source IN ({marks}) ORDER BY idx LIMIT ?",
                                   (*allowed, limit)).fetchall()
            out = [c for c in (self.chunk(r["id"]) for r in rows) if c]
        return out

    # ------------------------------------------------------------ plan
    def plan_lessons(self, rows: list[dict]) -> int:
        n = 0
        with self._lock, self.tx():
            for r in rows:
                cur = self.db.execute("INSERT OR IGNORE INTO plan(lesson,subject,module,module_title,level,title,brief,ord) "
                                      "VALUES(?,?,?,?,?,?,?,?)",
                                      (r["lesson"], r["subject"], r["module"], r["module_title"], r["level"],
                                       r["title"], r.get("brief", ""), r["ord"]))
                n += cur.rowcount
        return n

    def plan(self, subject: str | None = None) -> list[dict]:
        if subject:
            rows = self.db.execute("SELECT * FROM plan WHERE subject=? ORDER BY ord", (subject,))
        else:
            rows = self.db.execute("SELECT * FROM plan ORDER BY subject, ord")
        return [dict(r) for r in rows.fetchall()]

    def plan_row(self, lesson: str) -> dict | None:
        r = self.db.execute("SELECT * FROM plan WHERE lesson=?", (lesson,)).fetchone()
        return dict(r) if r else None

    def set_plan_state(self, lesson: str, state: str) -> None:
        with self._lock:
            self.db.execute("UPDATE plan SET state=? WHERE lesson=?", (state, lesson))

    def next_ord(self, subject: str) -> int:
        r = self.db.execute("SELECT MAX(ord) FROM plan WHERE subject=?", (subject,)).fetchone()
        return (r[0] or 0) + 1


class _Tx:
    def __init__(self, store: Store):
        self.s = store

    def __enter__(self):
        self.s.db.execute("BEGIN IMMEDIATE")
        return self.s

    def __exit__(self, et, ev, tb):
        self.s.db.execute("ROLLBACK" if et else "COMMIT")
        return False
