"""Turns files, links and allowlisted public sources into searchable chunks.

Automatic fetching only uses ALLOWED_DOMAINS. Files and links the owner adds
by hand are always accepted (the owner chose them) and are marked 'manual'.
"""
from __future__ import annotations

import hashlib
import html
import io
import re
from pathlib import Path
from urllib.parse import quote, urlparse

import httpx

from .store import Store

UA = "ManzilStudio/2.0 (private non-commercial study app)"
ALLOWED_DOMAINS = (
    "navcen.uscg.gov", "un.org", "icrc.org", "ihl-databases.icrc.org", "noaa.gov", "weather.gov",
    "en.wikipedia.org", "imo.org", "paknavy.gov.pk", "indiannavy.gov.in", "pib.gov.in", "mod.gov.in",
    "msi.nga.mil", "fpsc.gov.pk", "pakistancode.gov.pk", "na.gov.pk", "openstax.org",
)
CHUNK = 1400

# Fixed starting sources per subject (checked to respond, 31 Dec 2026).
# Everything else is found automatically through Wikipedia search per lesson.
SEEDS: dict[str, list[tuple[str, str]]] = {
    "ror": [("USCG Navigation Rules and Regulations Handbook (COLREGs)",
             "https://www.navcen.uscg.gov/sites/default/files/pdf/navRules/navrules.pdf")],
    "maritime-law": [("United Nations Convention on the Law of the Sea (1982)",
                      "https://www.un.org/depts/los/convention_agreements/texts/unclos/unclos_e.pdf"),
                     ("San Remo Manual on International Law Applicable to Armed Conflicts at Sea (ICRC)",
                      "https://ihl-databases.icrc.org/en/ihl-treaties/san-remo-manual-1994")],
    "oceanography": [("NOAA Ocean Service education", "https://oceanservice.noaa.gov/education/")],
    "meteorology": [("NOAA JetStream: online school for weather", "https://www.weather.gov/jetstream/")],
}
WIKI_SEEDS: dict[str, list[str]] = {
    "ror": ["International Regulations for Preventing Collisions at Sea", "Navigation light", "Day shape"],
    "celestial-nav": ["Celestial navigation", "Sextant", "Sight reduction", "Nautical almanac", "Intercept method"],
    "ship-construction": ["Ship stability", "Metacentric height", "Hull (watercraft)", "Free surface effect", "Plimsoll line"],
    "meteorology": ["Tropical cyclone", "Monsoon", "Weather front", "Beaufort scale", "Atmospheric pressure"],
    "oceanography": ["Ocean current", "Tide", "Thermocline", "Arabian Sea", "Indian Ocean"],
    "communications": ["International maritime signal flags", "NATO phonetic alphabet", "Morse code",
                       "Global Maritime Distress and Safety System", "Procedure word"],
    "marine-engineering": ["Marine propulsion", "Marine diesel engine", "Combined diesel and gas", "Propeller (marine)"],
    "maritime-law": ["United Nations Convention on the Law of the Sea", "Exclusive economic zone", "Territorial waters",
                     "San Remo Manual on International Law Applicable to Armed Conflicts at Sea"],
    "naval-history": ["Pakistan Navy", "Operation Dwarka", "PNS Ghazi", "Sinking of INS Khukri", "Operation Trident (1971)",
                      "Battle of Jutland", "Battle of Midway"],
    "maritime-strategy": ["Alfred Thayer Mahan", "Julian Corbett", "Sea denial", "Command of the sea", "Sea lines of communication"],
    "indian-orbit": ["Indian Navy", "List of active Indian Navy ships", "Western Naval Command", "Eastern Naval Command",
                     "Southern Naval Command", "Andaman and Nicobar Command", "INS Vikrant (2013)", "INS Vikramaditya",
                     "Visakhapatnam-class destroyer", "Kolkata-class destroyer", "Nilgiri-class frigate (2019)",
                     "Shivalik-class frigate", "Kalvari-class submarine", "Arihant-class submarine",
                     "BrahMos", "Barak 8", "Boeing P-8 Poseidon", "Indian Naval Air Arm"],
}


class IngestError(Exception):
    pass


def allowed(url: str) -> bool:
    host = (urlparse(url).hostname or "").lower()
    return any(host == d or host.endswith("." + d) for d in ALLOWED_DOMAINS)


def source_id(kind: str, ref: str) -> str:
    return f"{kind}:{hashlib.sha1(ref.encode('utf-8')).hexdigest()[:12]}"


def chunk_text(text: str, size: int = CHUNK) -> list[str]:
    """Splits on paragraph and sentence boundaries into ~size character pieces."""
    text = re.sub(r"[ \t\u00a0]+", " ", text.replace("\r", ""))
    text = re.sub(r"\n{3,}", "\n\n", text).strip()
    paras = [p.strip() for p in re.split(r"\n\s*\n", text) if p.strip()]
    out, cur = [], ""
    for p in paras:
        pieces = [p] if len(p) <= size else re.split(r"(?<=[.!?])\s+", p)
        for piece in pieces:
            while len(piece) > size:              # very long sentence: hard cut
                out.append(piece[:size])
                piece = piece[size:]
            if len(cur) + len(piece) + 1 > size and cur:
                out.append(cur.strip())
                cur = ""
            cur += piece + ("\n" if piece is p else " ")
    if cur.strip():
        out.append(cur.strip())
    return [c for c in out if len(c) > 40]


# ---------------------------------------------------------------- readers
def read_pdf(data: bytes) -> str:
    from pypdf import PdfReader
    reader = PdfReader(io.BytesIO(data))
    return "\n\n".join((p.extract_text() or "") for p in reader.pages)


def read_docx(data: bytes) -> str:
    import docx
    d = docx.Document(io.BytesIO(data))
    parts = [p.text for p in d.paragraphs]
    for t in d.tables:
        for row in t.rows:
            parts.append(" | ".join(c.text for c in row.cells))
    return "\n\n".join(parts)


def html_to_text(raw: str) -> tuple[str, str]:
    m = re.search(r"(?is)<title[^>]*>(.*?)</title>", raw)
    title = html.unescape(m.group(1)).strip() if m else ""
    raw = re.sub(r"(?is)<(script|style|noscript|svg|nav|footer|header|form|aside)[^>]*>.*?</\1>", " ", raw)
    raw = re.sub(r"(?i)<(br|/p|/div|/h[1-6]|/li|/tr)[^>]*>", "\n\n", raw)
    text = html.unescape(re.sub(r"(?s)<[^>]+>", " ", raw))
    return title, text


def read_bytes(name: str, data: bytes, content_type: str = "") -> tuple[str, str]:
    """Returns (title, text) for a PDF, Word, HTML or plain text document."""
    low = name.lower()
    if low.endswith(".pdf") or "pdf" in content_type or data[:5] == b"%PDF-":
        return Path(name).stem, read_pdf(data)
    if low.endswith(".docx") or "officedocument.wordprocessingml" in content_type:
        return Path(name).stem, read_docx(data)
    text = data.decode("utf-8", errors="replace")
    if low.endswith((".html", ".htm")) or "html" in content_type or "<html" in text[:2000].lower():
        t, body = html_to_text(text)
        return t or Path(name).stem, body
    return Path(name).stem, text


def _client() -> httpx.Client:
    return httpx.Client(timeout=httpx.Timeout(90, connect=20), follow_redirects=True,
                        headers={"User-Agent": UA, "Accept-Language": "en"})


def fetch_url(url: str, client: httpx.Client | None = None) -> tuple[str, str]:
    c = client or _client()
    try:
        r = c.get(url)
        if r.status_code in (403, 406):       # some government sites refuse unknown agents
            r = c.get(url, headers={"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) ManzilStudio/2.0"})
        r.raise_for_status()
        if len(r.content) > 40_000_000:
            raise IngestError("File is larger than 40 MB.")
        return read_bytes(urlparse(url).path or url, r.content, r.headers.get("content-type", ""))
    except httpx.HTTPError as e:
        raise IngestError(f"Could not download {url}: {e}") from e
    finally:
        if client is None:
            c.close()


def wiki_text(title: str, client: httpx.Client | None = None) -> tuple[str, str, str]:
    """Plain text of an English Wikipedia article: (title, url, text)."""
    c = client or _client()
    try:
        r = c.get("https://en.wikipedia.org/w/api.php", params={
            "action": "query", "format": "json", "prop": "extracts", "explaintext": 1,
            "redirects": 1, "titles": title})
        r.raise_for_status()
        pages = r.json().get("query", {}).get("pages", {})
        page = next(iter(pages.values()), {})
        if "missing" in page or not page.get("extract"):
            raise IngestError(f"Wikipedia has no article '{title}'.")
        t = page["title"]
        text = re.split(r"\n== (See also|References|External links|Notes|Further reading|Bibliography) ==", page["extract"])[0]
        return t, f"https://en.wikipedia.org/wiki/{quote(t.replace(' ', '_'))}", text
    except httpx.HTTPError as e:
        raise IngestError(f"Wikipedia did not answer: {e}") from e
    finally:
        if client is None:
            c.close()


def wiki_search(query: str, n: int = 2, client: httpx.Client | None = None) -> list[str]:
    c = client or _client()
    try:
        r = c.get("https://en.wikipedia.org/w/api.php", params={
            "action": "query", "format": "json", "list": "search", "srsearch": query, "srlimit": n})
        r.raise_for_status()
        return [h["title"] for h in r.json().get("query", {}).get("search", [])]
    except httpx.HTTPError:
        return []
    finally:
        if client is None:
            c.close()


# ---------------------------------------------------------------- into the store
def add_text(store: Store, kind: str, ref: str, title: str, text: str, subject: str = "", url: str = "") -> str:
    chunks = chunk_text(text)
    if not chunks:
        raise IngestError(f"No readable text in '{title}'. Scanned PDFs need to be text PDFs.")
    sid = source_id(kind, ref)
    store.add_source(sid, kind, title[:200] or ref, url, subject, chunks)
    return sid


def add_file(store: Store, path: str, subject: str = "") -> str:
    p = Path(path)
    if not p.is_file():
        raise IngestError(f"File not found: {path}")
    if p.suffix.lower() not in (".pdf", ".docx", ".txt", ".md", ".html", ".htm"):
        raise IngestError("Use a PDF, Word (.docx), text or HTML file.")
    title, text = read_bytes(p.name, p.read_bytes())
    return add_text(store, "manual", str(p.resolve()), title, text, subject)


def add_link(store: Store, url: str, subject: str = "", manual: bool = True) -> str:
    if not re.match(r"^https?://", url):
        raise IngestError("A link must start with http:// or https://")
    if not manual and not allowed(url):
        raise IngestError(f"{urlparse(url).hostname} is not on the allowlist.")
    m = re.match(r"^https?://en\.wikipedia\.org/wiki/([^?#]+)", url)
    if m:
        from urllib.parse import unquote
        title, link, text = wiki_text(unquote(m.group(1)).replace("_", " "))
        return add_text(store, "manual" if manual else "wiki", link, f"Wikipedia: {title}", text, subject, link)
    title, text = fetch_url(url)
    return add_text(store, "manual" if manual else "web", url, title or url, text, subject, url)


def add_wiki(store: Store, title: str, subject: str) -> str:
    t, link, text = wiki_text(title)
    return add_text(store, "wiki", link, f"Wikipedia: {t}", text, subject, link)


def collect_subject(store: Store, subject: str, log=lambda m: None) -> int:
    """Fetches the fixed seed sources for a subject. Failures are logged, not fatal."""
    n = 0
    with _client() as c:
        for title, url in SEEDS.get(subject, []):
            try:
                _, text = fetch_url(url, c)
                add_text(store, "web", url, title, text, subject, url)
                n += 1
            except Exception as e:  # noqa: BLE001 - one bad source must not stop the rest
                log(f"Source skipped ({title}): {e}")
        for title in WIKI_SEEDS.get(subject, []):
            try:
                t, link, text = wiki_text(title, c)
                add_text(store, "wiki", link, f"Wikipedia: {t}", text, subject, link)
                n += 1
            except Exception as e:  # noqa: BLE001
                log(f"Source skipped ({title}): {e}")
    return n
