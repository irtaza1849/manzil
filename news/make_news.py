"""Makes today's news file for the Manzil app.

Runs every morning on GitHub (see .github/workflows/news.yml).
1. Reads headlines and short descriptions from public RSS feeds.
2. Asks Gemini to write ORIGINAL short summaries (never copying article text),
   up to 5 national and 5 international stories, each with why it matters for CSS,
   key terms, one question, the source, the date and the link.
3. Checks the answer and saves news/latest.json and news/archive/YYYY-MM-DD.json.

The Gemini key comes from the GEMINI_API_KEY secret. If it is missing, the job stops quietly.
"""

from __future__ import annotations

import datetime as dt
import email.utils
import html
import json
import os
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

FEEDS = [
    ("Dawn", "https://www.dawn.com/feeds/home"),
    ("The Express Tribune", "https://tribune.com.pk/feed/home"),
    ("The News", "https://www.thenews.com.pk/rss/1/1"),
    ("BBC News", "https://feeds.bbci.co.uk/news/world/rss.xml"),
    ("Al Jazeera", "https://www.aljazeera.com/xml/rss/all.xml"),
]

MAX_AGE_HOURS = 36
OUT = Path(__file__).resolve().parent
PKT = dt.timezone(dt.timedelta(hours=5))

PROMPT = """You prepare a daily current-affairs page for students of Pakistan's CSS exam.
Below are today's headlines with short descriptions from news websites (JSON list, each with an id).

Choose the most exam-relevant stories: up to 5 about Pakistan ("national") and up to 5 about the world ("international").
Prefer policy, economy, foreign relations, law, environment, science and governance. Skip crime, celebrity and sport unless nationally important.

For each chosen story write, IN YOUR OWN WORDS (never copy a sentence from the description):
- "id": the id of the headline you used (exactly as given)
- "title": a short neutral title
- "summary": 2 or 3 plain sentences, only facts given in that headline and description; add nothing else
- "why": one sentence on why it matters for CSS (name the paper, e.g. Current Affairs, Pakistan Affairs, Economics)
- "terms": 1 to 3 key terms a student should know
- "question": one short question to think about

Return JSON only: {"national": [...], "international": [...]}.
Do not invent facts, numbers or quotes. If unsure, leave the story out.

Headlines:
"""


def fetch(url: str, timeout: int = 25) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "Manzil-news-bot"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def clean(text: str) -> str:
    text = re.sub(r"<[^>]+>", " ", html.unescape(text or ""))
    return re.sub(r"\s+", " ", text).strip()


def parse_feed(source: str, data: bytes, now: dt.datetime) -> list[dict]:
    """Reads RSS 2.0 items. Keeps items newer than MAX_AGE_HOURS (or undated ones)."""
    items = []
    root = ET.fromstring(data)
    for it in root.iter("item"):
        title = clean(it.findtext("title", ""))
        link = (it.findtext("link", "") or "").strip()
        desc = clean(it.findtext("description", ""))[:400]
        pub = it.findtext("pubDate", "")
        when = None
        if pub:
            try:
                when = email.utils.parsedate_to_datetime(pub)
                if when.tzinfo is None:
                    when = when.replace(tzinfo=dt.timezone.utc)
            except (TypeError, ValueError):
                when = None
        if when is not None and (now - when).total_seconds() > MAX_AGE_HOURS * 3600:
            continue
        if title and link.startswith("http"):
            items.append({"source": source, "title": title, "description": desc, "link": link,
                          "date": when.astimezone(PKT).strftime("%d %b %Y") if when else ""})
    return items


def collect(now: dt.datetime) -> list[dict]:
    all_items: list[dict] = []
    for source, url in FEEDS:
        try:
            got = parse_feed(source, fetch(url), now)[:15]
            print(f"{source}: {len(got)} recent items")
            all_items += got
        except Exception as e:  # one bad feed must not stop the others
            print(f"{source}: skipped ({e})")
    seen = set()
    unique = []
    for i in all_items:
        if i["link"] not in seen:
            seen.add(i["link"])
            unique.append(i)
    for n, i in enumerate(unique):
        i["id"] = f"h{n}"
    return unique


def ask_gemini(key: str, model: str, prompt: str) -> str:
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
    body = {
        "contents": [{"role": "user", "parts": [{"text": prompt}]}],
        "generationConfig": {"temperature": 0.2, "responseMimeType": "application/json"},
    }
    req = urllib.request.Request(url, data=json.dumps(body).encode(), method="POST",
                                 headers={"Content-Type": "application/json", "x-goog-api-key": key})
    with urllib.request.urlopen(req, timeout=120) as r:
        res = json.loads(r.read())
    parts = res["candidates"][0]["content"]["parts"]
    return "".join(p.get("text", "") for p in parts)


def build(items: list[dict], answer: str, today: str) -> dict:
    """Checks Gemini's answer against the real headlines: every story must point to a real one.
    Source, link and date always come from the feed, never from the AI."""
    text = answer.strip()
    text = re.sub(r"^```(json)?|```$", "", text).strip()
    data = json.loads(text)
    by_id = {i["id"]: i for i in items}
    out = {"date": today, "national": [], "international": [],
           "note": "Summaries written by AI from headlines. Check the original before quoting."}
    used = set()
    for part in ("national", "international"):
        for s in data.get(part, []) or []:
            src = by_id.get(str(s.get("id", "")))
            if not src or src["link"] in used:
                continue
            title = clean(str(s.get("title", "")))[:140]
            summary = clean(str(s.get("summary", "")))[:600]
            if not title or not summary:
                continue
            # Never publish copied text: reject a summary that repeats the description word for word.
            if src["description"] and summary.lower() in src["description"].lower():
                continue
            used.add(src["link"])
            out[part].append({
                "title": title,
                "summary": summary,
                "why": clean(str(s.get("why", "")))[:300],
                "terms": [clean(str(t))[:60] for t in (s.get("terms") or [])][:3],
                "question": clean(str(s.get("question", "")))[:200],
                "source": src["source"],
                "link": src["link"],
                "date": src["date"],
            })
            if len(out[part]) >= 5:
                break
    return out


def main() -> int:
    key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not key:
        print("GEMINI_API_KEY is not set. Add it in GitHub > Settings > Secrets > Actions. Skipping.")
        return 0
    model = os.environ.get("GEMINI_MODEL", "").strip() or "gemini-helium"
    now = dt.datetime.now(dt.timezone.utc)
    today = now.astimezone(PKT).strftime("%d %B %Y")
    items = collect(now)
    if len(items) < 3:
        print("Too few headlines today. Keeping yesterday's news.")
        return 0
    headlines = [{"id": i["id"], "source": i["source"], "title": i["title"], "description": i["description"]} for i in items]
    try:
        answer = ask_gemini(key, model, PROMPT + json.dumps(headlines, ensure_ascii=False))
        news = build(items, answer, today)
    except Exception as e:
        print(f"Gemini step failed: {e}. Keeping yesterday's news.")
        return 0
    if not news["national"] and not news["international"]:
        print("No usable stories. Keeping yesterday's news.")
        return 0
    text = json.dumps(news, ensure_ascii=False, indent=1)
    (OUT / "latest.json").write_text(text, encoding="utf-8")
    arch = OUT / "archive"
    arch.mkdir(exist_ok=True)
    (arch / (now.astimezone(PKT).strftime("%Y-%m-%d") + ".json")).write_text(text, encoding="utf-8")
    print(f"Saved {len(news['national'])} national and {len(news['international'])} international stories.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
