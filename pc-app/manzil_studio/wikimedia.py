"""Free-licence photos from Wikimedia Commons, with credit.

Commons files are read through the English Wikipedia API (it serves the
shared Commons repository), because commons.wikimedia.org does not always
resolve on every network. Only free licences pass; each photo keeps its
author, licence, source page and the date it was cached.
"""
from __future__ import annotations

import datetime as dt
import hashlib
import html
import re
from pathlib import Path

import httpx

from .ingest import UA

APIS = ("https://en.wikipedia.org/w/api.php", "https://commons.wikimedia.org/w/api.php")
FREE = re.compile(r"^(cc[ -]?by(-sa)?[ -]?\d|cc0|public domain|pd|godl|gfdl|attribution)", re.I)
NOT_FREE = re.compile(r"\b(nc|nd|non-?commercial|no ?deriv|fair use|copyrighted)\b", re.I)
SKIP = re.compile(r"(logo|flag|icon|commons-|symbol|ensign|map|locator|shackle|question|edit-|wiki)", re.I)


def _plain(s: str) -> str:
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", "", s or ""))).strip()


def licence_ok(name: str) -> bool:
    return bool(name) and bool(FREE.search(name.strip())) and not NOT_FREE.search(name)


class Commons:
    def __init__(self, client: httpx.Client | None = None):
        self.c = client or httpx.Client(timeout=httpx.Timeout(60, connect=20), follow_redirects=True,
                                        headers={"User-Agent": UA})

    def _get(self, params: dict) -> dict:
        last: Exception | None = None
        for api in APIS:
            try:
                r = self.c.get(api, params={"format": "json", **params})
                r.raise_for_status()
                return r.json()
            except (httpx.HTTPError, ValueError) as e:
                last = e
        raise RuntimeError(f"Wikimedia did not answer: {last}")

    def article_files(self, article: str, limit: int = 30) -> list[str]:
        d = self._get({"action": "query", "titles": article, "prop": "images", "imlimit": limit, "redirects": 1})
        out = []
        for p in d.get("query", {}).get("pages", {}).values():
            for im in p.get("images", []):
                t = im["title"]
                if t.lower().endswith((".jpg", ".jpeg", ".png", ".webp")) and not SKIP.search(t):
                    out.append(t)
        return out

    def info(self, titles: list[str], width: int = 960) -> list[dict]:
        """Licence-checked metadata for files. Non-free files are dropped."""
        out = []
        for i in range(0, len(titles), 20):
            d = self._get({"action": "query", "titles": "|".join(titles[i:i + 20]), "prop": "imageinfo",
                           "iiprop": "url|extmetadata|size", "iiurlwidth": width,
                           "iiextmetadatafilter": "LicenseShortName|Artist|Credit|DateTimeOriginal|ImageDescription"})
            for p in d.get("query", {}).get("pages", {}).values():
                ii = (p.get("imageinfo") or [{}])[0]
                meta = ii.get("extmetadata", {})
                lic = _plain(meta.get("LicenseShortName", {}).get("value", ""))
                if not ii.get("url") or not licence_ok(lic):
                    continue
                out.append({
                    "title": p["title"],
                    "thumb": ii.get("thumburl") or ii["url"],
                    "page": ii.get("descriptionurl", ""),
                    "licence": lic,
                    "author": _plain(meta.get("Artist", {}).get("value", "")) or "Unknown author",
                    "description": _plain(meta.get("ImageDescription", {}).get("value", ""))[:300],
                    "taken": _plain(meta.get("DateTimeOriginal", {}).get("value", ""))[:20],
                })
        return out

    def photos_for(self, article: str, n: int = 4) -> list[dict]:
        return self.info(self.article_files(article))[:n]

    def download(self, photo: dict, media_dir: Path) -> dict:
        """Saves the thumbnail into content/media and returns a Figure dict."""
        url = photo["thumb"].split("?")[0]
        ext = Path(url).suffix.lower() if Path(url).suffix.lower() in (".jpg", ".jpeg", ".png", ".webp") else ".jpg"
        name = hashlib.sha1(photo["title"].encode()).hexdigest()[:16] + ext
        media_dir.mkdir(parents=True, exist_ok=True)
        dest = media_dir / name
        if not dest.is_file():
            r = self.c.get(url)
            r.raise_for_status()
            if len(r.content) > 600_000:
                raise RuntimeError("Photo too large for slow phones; skipped.")
            dest.write_bytes(r.content)
        caption = photo["description"] or photo["title"].removeprefix("File:").rsplit(".", 1)[0]
        return {"kind": "image", "caption": caption[:200], "image": f"media/{name}",
                "credit": f"{photo['author']}, via Wikimedia Commons"[:200], "licence": photo["licence"],
                "sourceUrl": photo["page"],
                "spec": {"cached": dt.date.today().isoformat(), "taken": photo["taken"]}}
