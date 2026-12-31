"""Gemini client that stays inside the free limits.

Before each call it checks the per-minute and per-day caps (counted in the
store, so they survive restarts). On 429/500/503 it backs off with jitter,
following Google's retryDelay when given. The transport can be swapped for
tests or for another AI service.
"""
from __future__ import annotations

import hashlib
import json
import random
import re
import time
from typing import Callable

import httpx

from .store import Store

API = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
Transport = Callable[[str, dict, dict], tuple[int, dict]]


class QuotaWait(Exception):
    """Not an error: the free limit is used up. `seconds` says when to try again."""
    def __init__(self, seconds: float, why: str):
        super().__init__(why)
        self.seconds = seconds


class KeyProblem(Exception):
    """The key is missing or Google rejected it. Work pauses until it is fixed."""


class GeminiError(Exception):
    pass


def http_transport(url: str, body: dict, headers: dict) -> tuple[int, dict]:
    with httpx.Client(timeout=httpx.Timeout(240, connect=20)) as c:
        r = c.post(url, json=body, headers=headers)
    try:
        data = r.json()
    except ValueError:
        data = {"error": {"message": r.text[:300]}}
    return r.status_code, data


def _retry_delay(data: dict) -> float | None:
    for d in (data.get("error") or {}).get("details") or []:
        v = d.get("retryDelay")
        if isinstance(v, str) and v.endswith("s"):
            try:
                return float(v[:-1])
            except ValueError:
                pass
    return None


def key_id(key: str) -> str:
    """A short label for counting calls per key; the key itself is never stored."""
    return hashlib.sha256(key.encode()).hexdigest()[:10] if key else ""


class Gemini:
    """One or more keys. Limits (rpm, rpd) count for each key on its own. When a key's daily
    limit is used up, or Google rejects it, the next key takes over; work waits only when
    every key is resting."""

    def __init__(self, key: str | list[str], model: str, store: Store, rpm: int = 8, rpd: int = 200,
                 transport: Transport | None = None, sleep: Callable[[float], None] = time.sleep,
                 max_tries: int = 5):
        self.keys = [k for k in ([key] if isinstance(key, str) else list(key)) if k]
        self.key = self.keys[0] if self.keys else ""
        self.model, self.store = model, store
        self.rpm, self.rpd = max(1, rpm), max(1, rpd)
        self.transport = transport or http_transport
        self.sleep = sleep
        self.max_tries = max_tries
        self.job: str | None = None          # set by the worker: the task these calls belong to

    # ---------------------------------------------------------------- task -> key
    def _bound(self) -> str | None:
        """The key that already did part of this task: the task stays with it."""
        if not self.job:
            return None
        who = self.store.get("jobkey:" + self.job)
        return next((k for k in self.keys if key_id(k) == who), None)

    def _bind(self, key: str) -> None:
        if self.job and len(self.keys) > 1 and not self._bound():
            self.store.put("jobkey:" + self.job, key_id(key))

    # ---------------------------------------------------------------- quota
    def _rest_until(self, key: str) -> float:
        return float(self.store.get("keyrest:" + key_id(key), 0) or 0)

    def _rest(self, key: str, seconds: float) -> None:
        self.store.put("keyrest:" + key_id(key), time.time() + seconds)

    def _wait_for(self, key: str) -> float:
        who = key_id(key)
        rest = self._rest_until(key) - time.time()
        if rest > 0:
            return max(rest, 91.0)
        if self.store.calls_since(86400, who) >= self.rpd:
            oldest = self.store.oldest_call_since(86400, who) or time.time()
            return max(91.0, oldest + 86400 - time.time())
        if self.store.calls_since(60, who) >= self.rpm:
            oldest = self.store.oldest_call_since(60, who) or time.time()
            return max(1.0, oldest + 60 - time.time())
        return 0.0

    def wait_needed(self) -> float:
        """Seconds until some key may be used (0 = go)."""
        return min((self._wait_for(k) for k in self.keys), default=0.0)

    def _pick(self) -> str:
        """The first key that may be used now; sleeps a little for the per-minute limit."""
        bound = self._bound()
        if bound:                                        # half done: wait for this key, don't switch
            w, i = self._wait_for(bound), self.keys.index(bound)
            if w > 90:
                raise QuotaWait(w, f"Key {i + 1} reached its daily limit; this task waits for it")
        else:
            w, i = min((self._wait_for(k), i) for i, k in enumerate(self.keys))
            if w > 90:
                raise QuotaWait(w, "Daily free limit reached" + (" on every key" if len(self.keys) > 1 else ""))
        if w > 0:
            self.sleep(w)
        self.key = self.keys[i]
        return self.key

    # ---------------------------------------------------------------- calls
    def ask(self, prompt: str, json_out: bool = True, temperature: float = 0.3) -> str:
        if not self.keys:
            raise KeyProblem("No Gemini key saved. Click Add key in Manzil Studio.")
        body = {"contents": [{"role": "user", "parts": [{"text": prompt}]}],
                "generationConfig": {"temperature": temperature,
                                     **({"responseMimeType": "application/json"} if json_out else {})}}
        url = API.format(model=self.model)
        delay = 4.0
        attempt = 0
        while attempt < self.max_tries:
            attempt += 1
            key = self._pick()
            headers = {"Content-Type": "application/json", "x-goog-api-key": key}
            self.store.record_call(key_id(key))
            try:
                status, data = self.transport(url, body, headers)
            except (httpx.TransportError, OSError) as e:
                status, data = 0, {"error": {"message": str(e)}}
            if status == 200:
                try:
                    parts = data["candidates"][0]["content"]["parts"]
                    text = "".join(p.get("text", "") for p in parts)
                except (KeyError, IndexError, TypeError):
                    raise GeminiError("Gemini gave no answer (it may have been blocked).")
                if not text.strip():
                    raise GeminiError("Gemini gave an empty answer.")
                self._bind(key)
                return text
            msg = (data.get("error") or {}).get("message", "")
            if status in (400, 401, 403) and re.search(r"api key|API_KEY|permission|unauthori", msg, re.I):
                if len(self.keys) > 1:
                    self._rest(key, 6 * 3600)          # a bad key: skip it for a while, use the others
                    if self.job and self._bound() == key:
                        self.store.db.execute("DELETE FROM kv WHERE k=?", ("jobkey:" + self.job,))
                    if any(self._rest_until(k) <= time.time() for k in self.keys):
                        attempt -= 1
                        continue
                raise KeyProblem("Google did not accept the key"
                                 + ("s" if len(self.keys) > 1 else "") + ". Add a new key in Manzil Studio.")
            if status == 404:
                raise KeyProblem(f"Model '{self.model}' was not found. Choose another model in Settings.")
            if status in (0, 429, 500, 502, 503, 504) and attempt < self.max_tries:
                hint = _retry_delay(data)
                wait = (hint if hint is not None else delay) + random.uniform(0, delay / 2)
                if status == 429 and wait > 90:
                    self._rest(key, wait)               # this key is used up: the next one goes on
                    if len(self.keys) > 1 and not self._bound() and self.wait_needed() <= 90:
                        attempt -= 1
                        continue
                    if self._bound():
                        raise QuotaWait(wait, f"Key {self.keys.index(key) + 1} reached its daily limit; this task waits for it")
                    raise QuotaWait(self.wait_needed() or wait, "Google says the free limit is used up")
                self.sleep(wait)
                delay = min(delay * 2, 64)
                continue
            if status == 429:
                raise QuotaWait(max(delay, 60), "Google says the free limit is used up")
            raise GeminiError(f"Gemini error {status}: {msg[:300]}")
        raise GeminiError("Gemini did not answer after several tries.")

    def ask_json(self, prompt: str, temperature: float = 0.3) -> dict:
        return parse_json(self.ask(prompt, json_out=True, temperature=temperature))


def parse_json(text: str) -> dict:
    t = re.sub(r"^\s*```(?:json)?\s*|\s*```\s*$", "", text.strip())
    try:
        v = json.loads(t)
    except ValueError:
        m = re.search(r"\{.*\}", t, re.S)
        if not m:
            raise GeminiError("Gemini did not return JSON.")
        v = json.loads(m.group(0))
    if not isinstance(v, dict):
        raise GeminiError("Gemini returned JSON that is not an object.")
    return v
