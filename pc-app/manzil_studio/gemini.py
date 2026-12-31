"""Gemini client that stays inside the free limits.

Before each call it checks the per-minute and per-day caps (counted in the
store, so they survive restarts). On 429/500/503 it backs off with jitter,
following Google's retryDelay when given. The transport can be swapped for
tests or for another AI service.
"""
from __future__ import annotations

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


class Gemini:
    def __init__(self, key: str, model: str, store: Store, rpm: int = 8, rpd: int = 200,
                 transport: Transport | None = None, sleep: Callable[[float], None] = time.sleep,
                 max_tries: int = 5):
        self.key, self.model, self.store = key, model, store
        self.rpm, self.rpd = max(1, rpm), max(1, rpd)
        self.transport = transport or http_transport
        self.sleep = sleep
        self.max_tries = max_tries

    # ---------------------------------------------------------------- quota
    def wait_needed(self) -> float:
        """Seconds to wait before the next call is allowed (0 = go)."""
        if self.store.calls_since(86400) >= self.rpd:
            oldest = self.store.oldest_call_since(86400) or time.time()
            return max(60.0, oldest + 86400 - time.time())
        if self.store.calls_since(60) >= self.rpm:
            oldest = self.store.oldest_call_since(60) or time.time()
            return max(1.0, oldest + 60 - time.time())
        return 0.0

    def _gate(self) -> None:
        w = self.wait_needed()
        if w > 90:
            raise QuotaWait(w, "Daily free limit reached")
        if w > 0:
            self.sleep(w)

    # ---------------------------------------------------------------- calls
    def ask(self, prompt: str, json_out: bool = True, temperature: float = 0.3) -> str:
        if not self.key:
            raise KeyProblem("No Gemini key saved. Click Add key in Manzil Studio.")
        body = {"contents": [{"role": "user", "parts": [{"text": prompt}]}],
                "generationConfig": {"temperature": temperature,
                                     **({"responseMimeType": "application/json"} if json_out else {})}}
        headers = {"Content-Type": "application/json", "x-goog-api-key": self.key}
        url = API.format(model=self.model)
        delay = 4.0
        for attempt in range(1, self.max_tries + 1):
            self._gate()
            self.store.record_call()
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
                return text
            msg = (data.get("error") or {}).get("message", "")
            if status in (400, 401, 403) and re.search(r"api key|API_KEY|permission|unauthori", msg, re.I):
                raise KeyProblem("Google did not accept the key. Add a new key in Manzil Studio.")
            if status == 404:
                raise KeyProblem(f"Model '{self.model}' was not found. Choose another model in Settings.")
            if status in (0, 429, 500, 502, 503, 504) and attempt < self.max_tries:
                hint = _retry_delay(data)
                wait = (hint if hint is not None else delay) + random.uniform(0, delay / 2)
                if status == 429 and wait > 90:
                    raise QuotaWait(wait, "Google says the free limit is used up")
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
