"""Planner, generator, critic and the job handlers that tie them together.

Flow for each subject:
  source_fetch -> syllabus_plan (per level) -> draft_lesson -> critic_verify
  -> media_build (photos, when asked for) -> lesson written -> pack_release

The critic is a gate, not a label: a lesson that fails is rewritten with the
critic's fixes; after the allowed rewrites it is quarantined on this PC and
never published.
"""
from __future__ import annotations

import datetime as dt
import json
import re
from pathlib import Path

from pydantic import ValidationError

from . import ingest
from .catalog import seed_v3
from .config import Settings, home_dir
from .gemini import Gemini, GeminiError
from .schemas import Catalog, CriticVerdict, Lesson
from .store import Store

FIGURE_HELP = """Figure kinds you may use in visual.figures (2 or more where helpful):
- {"kind":"table","caption":"...","spec":{"head":["A","B"],"rows":[["..",".."]]}}
- {"kind":"timeline","caption":"...","spec":{"items":[{"date":"1947","text":"..."}]}}
- {"kind":"chart","caption":"...","spec":{"type":"bar","labels":["a","b"],"values":[1,2],"unit":"%"}}
- {"kind":"colregs","caption":"...","spec":{"vessel":"<vessel id>","aspect":"bow|port|starboard|stern|all"}}
- {"kind":"colregs","caption":"...","spec":{"situation":"head-on|crossing|overtaking","giveWay":"own|other|both"}}
- {"kind":"dayshape","caption":"...","spec":{"vessel":"<vessel id>"}}
- {"kind":"signal","caption":"...","spec":{"signal":"<signal id>"}}
Vessel ids: {vessels}
Signal ids: {signals}
Do not invent image files. To ask for real photos, list Wikipedia article titles in "photoArticles"."""

PLAN_PROMPT = """You plan the syllabus of one subject for Manzil, a study app (Pakistan; CSS exam and naval study).
Subject: {subject}
Section: {section}
Level: {level}
About: {summary}
Already planned (do not repeat): {existing}
Source titles available: {sources}

Return JSON: {{"modules":[{{"title":"...","lessons":[{{"title":"...","brief":"one sentence: what this 6-minute lesson teaches"}}]}}]}}
Rules: {min_mod}-{max_mod} modules in teaching order, 4-8 lessons each, each lesson one idea, simple to hard.
Only topics the sources can support. Simple English."""

DRAFT_PROMPT = """You write one 6-minute lesson for Manzil, a study app for learners in Pakistan.
Subject: {subject}   Level: {level}   Module: {module}
Lesson title: {title}
What it teaches: {brief}

Use ONLY facts found in these source excerpts. Each excerpt has an id in [brackets].
{chunks}

Return JSON with exactly these keys:
{{"title":str,"minutes":6,"goal":str,"recall":[{{"prompt":str,"answer":str}}],"idea":str,
"visual":{{"layout":"carousel","figures":[...]}},
"activity":{{"kind":"order|match|gap|fix","prompt":str,"items":[...],"pairs":[...],"text":str,"answers":[...]}},
"example":str,"quiz":[{{"q":str,"options":[4 strings],"answer":index,"why":str}}],
"summary":[3-5 strings],"sources":[{{"id":"<excerpt id>"}}],"deeper":str,"examQuestion":str,
"glossary":[{{"word":str,"urdu":"Urdu in Urdu script","roman":"roman Urdu","meaning":str,"context":str}}],
"photoArticles":[optional Wikipedia article titles]}}

Rules:
- recall: 1-2 questions about earlier knowledge, asked before the idea is taught.
- idea: the one big idea in 120-220 words, short paragraphs, simple English.
- activity: order needs 3-6 items in the correct order; match needs items and pairs of equal length, pairs in matching order;
  gap: text with ___ for each blank and one answer per blank; fix: text with one mistake and answers = [corrected text].
- example: a Pakistani example or context (Pakistan, its navy, its coast, its history or daily life) that the sources support.
- quiz: 4-6 questions; one correct option each; wrong options plausible.
- sources: ids of the excerpts you used (only ids shown above).
- deeper: 150-300 more words for keen learners. examQuestion: one exam-style question (never claim it came from a past paper).
- glossary: 2-5 hard words with correct Urdu meanings.
- No facts beyond the excerpts. No names of private people.
{extra}
{figures}"""

CRITIC_PROMPT = """You are a strict fact checker for a study app. Check this lesson against the source excerpts only.
Source excerpts:
{chunks}

Lesson JSON:
{lesson}

List every factual claim (dates, numbers, names, rules, definitions, quiz answers). For each, say whether the excerpts
support it. Also check that each quiz answer is correct and only one option is correct, and that nothing is presented
as a past exam paper.
Return JSON: {{"passed":bool,"score":0-100,"claims":[{{"text":str,"supported":bool,"source":"excerpt id","note":str}}],
"problems":[str],"fixes":[str]}}
passed is true only if every claim is supported and every quiz answer is correct."""

PAST_PAPER = re.compile(r"\b(CSS|FPSC|PMS)\s*[-–]?\s*(19|20)\d\d\b|past paper|asked in (the )?(CSS|exam)", re.I)
YEAR = re.compile(r"\b(1[5-9]\d\d|20[0-4]\d)\b")


class Pipeline:
    def __init__(self, settings: Settings, store: Store, gemini: Gemini, log=None):
        self.s, self.store, self.ai = settings, store, gemini
        self.log = log or (lambda m: store.note(m))
        self.v3 = settings.content_dir / "v3"
        from .workspace import ensure
        ensure(settings, self.log)
        if not (self.v3 / "catalog.json").is_file():
            for n in seed_v3(settings.content_dir):
                self.log(n)

    # ------------------------------------------------------------ catalog io
    def catalog(self) -> dict:
        return json.loads((self.v3 / "catalog.json").read_text("utf-8"))

    def save_catalog(self, cat: dict) -> None:
        from .catalog import normalise
        cat = normalise(cat)
        tmp = self.v3 / "catalog.json.tmp"
        tmp.write_text(json.dumps(cat, ensure_ascii=False, indent=1), "utf-8", newline="\n")
        tmp.replace(self.v3 / "catalog.json")

    def subject(self, sid: str, cat: dict | None = None) -> dict:
        cat = cat or self.catalog()
        for s in cat["subjects"]:
            if s["id"] == sid:
                return s
        raise KeyError(f"No subject {sid}")

    def section_title(self, sec: str) -> str:
        return next((x["title"] for x in self.catalog()["sections"] if x["id"] == sec), sec)

    # ------------------------------------------------------------ scheduling
    def schedule_all(self) -> int:
        """Queues source collection for every enabled subject that has no plan yet."""
        n = 0
        for s in sorted(self.catalog()["subjects"], key=lambda x: x["priority"]):
            if s["enabled"] and not self.store.plan(s["id"]):
                n += self.store.enqueue("source_fetch", f"src:{s['id']}", {"subject": s["id"]}, priority=s["priority"])
        return n

    def schedule_release(self) -> None:
        if self.s.auto_publish:
            delay = self.s.publish_every_min * 60
            if not self.store.enqueue("pack_release", "release", {}, priority=1, delay=delay, replace_done=True):
                pass  # one release already waiting: it will include this change

    # ------------------------------------------------------------ handlers
    def handle(self, job: dict) -> None:
        getattr(self, "do_" + job["kind"])(job)

    def do_source_fetch(self, job: dict) -> None:
        sid = job["payload"]["subject"]
        subj = self.subject(sid)
        got = ingest.collect_subject(self.store, sid, self.log)
        if got == 0 and not self.store.sources(sid):
            for title in ingest.wiki_search(f"{subj['title']} {subj.get('summary', '')}", 3):
                try:
                    ingest.add_wiki(self.store, title, sid)
                    got += 1
                except ingest.IngestError as e:
                    self.log(str(e))
        self.log(f"{subj['title']}: {got} sources collected.")
        for lv in subj["levels"]:
            order = next(l["order"] for l in self.catalog()["levels"] if l["id"] == lv)
            self.store.enqueue("syllabus_plan", f"plan:{sid}:{lv}", {"subject": sid, "level": lv},
                               priority=subj["priority"] * 10 + order)

    def do_syllabus_plan(self, job: dict) -> None:
        sid, level = job["payload"]["subject"], job["payload"]["level"]
        subj = self.subject(sid)
        existing = [p["title"] for p in self.store.plan(sid)]
        srcs = [s["title"] for s in self.store.sources(sid)][:30]
        big = subj["priority"] <= 2
        res = self.ai.ask_json(PLAN_PROMPT.format(
            subject=subj["title"], section=self.section_title(subj["section"]), level=level,
            summary=subj.get("summary", ""), existing=json.dumps(existing[-60:]),
            sources=json.dumps(srcs), min_mod=5 if big else 3, max_mod=10 if big else 6))
        rows, ord_ = [], self.store.next_ord(sid)
        prefix = f"{sid[:14]}-{level[0]}"
        n_existing = len([p for p in self.store.plan(sid) if p["level"] == level])
        for mi, mod in enumerate(res.get("modules", [])):
            mtitle = str(mod.get("title", "")).strip()[:120]
            if not mtitle:
                continue
            mid = f"{sid[:20]}-{level[0]}-m{mi + 1:02d}"
            for les in mod.get("lessons", [])[:8]:
                title = str(les.get("title", "")).strip()[:140]
                if not title or title in existing:
                    continue
                n_existing += 1
                rows.append({"lesson": f"{prefix}{n_existing:03d}", "subject": sid, "module": mid,
                             "module_title": mtitle, "level": level, "title": title,
                             "brief": str(les.get("brief", ""))[:300], "ord": ord_})
                ord_ += 1
        if not rows:
            raise GeminiError("The planner returned no lessons.")
        self.store.plan_lessons(rows)
        lv_order = next(l["order"] for l in self.catalog()["levels"] if l["id"] == level)
        for r in rows:
            self.store.enqueue("draft_lesson", f"draft:{r['lesson']}", {"lesson": r["lesson"], "round": 0},
                               priority=subj["priority"] * 10 + lv_order)
        self.log(f"{subj['title']} ({level}): {len(rows)} lessons planned.")

    # ---- drafting
    def _chunks_for(self, row: dict, subj: dict) -> list[dict]:
        query = f"{row['title']} {row['brief']} {row['module_title']}"
        chunks = self.store.search(query, subj["id"], 8)
        if len(chunks) < 4:   # find more automatically on Wikipedia
            for title in ingest.wiki_search(f"{row['title']} {subj['title']}", 2):
                try:
                    ingest.add_wiki(self.store, title, subj["id"])
                except ingest.IngestError:
                    continue
            chunks = self.store.search(query, subj["id"], 8)
        return chunks

    @staticmethod
    def _chunk_block(chunks: list[dict]) -> str:
        return "\n\n".join(f"[{c['id']}] ({c['title']})\n{c['text']}" for c in chunks)

    def _today_published(self) -> int:
        return self.store.get("published:" + dt.date.today().isoformat(), 0)

    def do_draft_lesson(self, job: dict) -> None:
        from .packs import ror_vocabulary
        p = job["payload"]
        row = self.store.plan_row(p["lesson"])
        if row is None:
            return
        if self._today_published() >= self.s.lessons_per_day:
            raise _Later(3600, "Daily lesson cap reached")
        subj = self.subject(row["subject"])
        chunks = job["checkpoint"].get("chunks_ids")
        chunks = [c for c in (self.store.chunk(i) for i in chunks)] if chunks else self._chunks_for(row, subj)
        chunks = [c for c in chunks if c]
        if not chunks:
            self.store.set_plan_state(row["lesson"], "no-sources")
            raise _Fail("No sources found for this lesson. Add a file or link for this subject.")
        self.store.checkpoint(job["id"], {"chunks_ids": [c["id"] for c in chunks]})
        vessels, signals = ror_vocabulary()
        extra = ""
        if p.get("fixes"):
            extra = "A checker rejected the last draft. Fix all of these:\n- " + "\n- ".join(p["fixes"][:12])
        if subj["id"] == "ror":
            extra += "\nUse several colregs/dayshape/signal figures: pictures matter most in this subject."
        if subj["id"] == "indian-orbit":
            extra += "\nGive dates ('as of <year>') for fleet facts, and list photoArticles for ships or classes named."
        prompt = DRAFT_PROMPT.format(subject=subj["title"], level=row["level"], module=row["module_title"],
                                     title=row["title"], brief=row["brief"], chunks=self._chunk_block(chunks),
                                     extra=extra, figures=FIGURE_HELP.replace("{vessels}", ", ".join(vessels))
                                     .replace("{signals}", ", ".join(signals)))
        draft = self.ai.ask_json(prompt, temperature=0.4)
        self.store.enqueue("critic_verify", f"critic:{row['lesson']}:{p['round']}",
                           {"lesson": row["lesson"], "round": p["round"], "draft": draft,
                            "chunks": [c["id"] for c in chunks]}, priority=job["priority"] - 1, replace_done=True)
        self.store.set_plan_state(row["lesson"], "drafted")

    # ---- critic
    def build_lesson(self, row: dict, draft: dict, chunk_ids: list[str]) -> dict:
        subj = self.subject(row["subject"])
        d = {k: v for k, v in draft.items() if k != "photoArticles"}
        known = {c: self.store.chunk(c) for c in chunk_ids}
        srcs, seen = [], set()
        for s in d.get("sources", []):
            cid = s.get("id") if isinstance(s, dict) else str(s)
            c = known.get(cid)
            if c and cid not in seen:
                seen.add(cid)
                srcs.append({"id": cid, "title": c["title"], "url": c.get("url", "")})
        d.update({"schema": 3, "id": row["lesson"], "subject": row["subject"], "module": row["module"],
                  "level": row["level"], "sources": srcs, "disclaimer": subj.get("disclaimer", ""),
                  "updated": dt.date.today().isoformat()})
        d.setdefault("title", row["title"])
        return d

    def mechanical_check(self, lesson: dict, chunk_ids: list[str]) -> list[str]:
        """Checks that need no AI. Any problem here fails the lesson."""
        problems = []
        try:
            Lesson.model_validate(lesson)
        except ValidationError as e:
            problems += [f"Format: {'.'.join(map(str, er['loc']))}: {er['msg']}" for er in e.errors()[:10]]
        if not lesson.get("sources"):
            problems.append("No valid source ids were cited.")
        text = json.dumps({k: lesson.get(k) for k in ("idea", "example", "quiz", "summary", "deeper", "examQuestion",
                                                       "activity", "recall", "visual")}, ensure_ascii=False)
        if PAST_PAPER.search(text):
            problems.append("Mentions a past paper or exam year. Never present anything as a past paper.")
        src_text = " ".join((self.store.chunk(c) or {}).get("text", "") for c in chunk_ids)
        missing = sorted({y for y in YEAR.findall(text) if y not in src_text})
        if missing:
            problems.append("These years are not in the sources: " + ", ".join(missing[:8]))
        return problems

    def do_critic_verify(self, job: dict) -> None:
        p = job["payload"]
        row = self.store.plan_row(p["lesson"])
        if row is None:
            return
        lesson = self.build_lesson(row, p["draft"], p["chunks"])
        problems = self.mechanical_check(lesson, p["chunks"])
        verdict = None
        if not problems:
            chunks = [self.store.chunk(c) for c in p["chunks"]]
            raw = self.ai.ask_json(CRITIC_PROMPT.format(chunks=self._chunk_block([c for c in chunks if c]),
                                                        lesson=json.dumps(lesson, ensure_ascii=False)), temperature=0)
            try:
                verdict = CriticVerdict.model_validate({**{"claims": [], "problems": [], "fixes": []}, **raw})
            except ValidationError:
                verdict = CriticVerdict(passed=False, score=0, problems=["Checker answer unreadable"], fixes=[])
            unsupported = [c for c in verdict.claims if not c.supported]
            if not verdict.passed or unsupported or verdict.score < 80:
                problems = verdict.problems + [f"Unsupported: {c.text}" for c in unsupported] + verdict.fixes
                problems = problems or ["The checker did not pass the lesson."]
        if problems:
            if p["round"] < self.s.max_rewrites:
                self.store.enqueue("draft_lesson", f"draft:{row['lesson']}",
                                   {"lesson": row["lesson"], "round": p["round"] + 1, "fixes": problems},
                                   priority=job["priority"], replace_done=True)
                self.store.set_plan_state(row["lesson"], "rewriting")
                self.log(f"Rewriting '{row['title']}' ({len(problems)} problems).")
            else:
                self.quarantine(row, lesson, problems, verdict)
            return
        photos = p["draft"].get("photoArticles") or []
        if photos:
            self.store.enqueue("media_build", f"media:{row['lesson']}",
                               {"lesson": row["lesson"], "lessonJson": lesson, "articles": photos[:4]},
                               priority=job["priority"], replace_done=True)
        else:
            self.publish_lesson(lesson)

    def quarantine(self, row: dict, lesson: dict, problems: list[str], verdict) -> None:
        q = home_dir() / "quarantine"
        q.mkdir(exist_ok=True)
        (q / f"{row['lesson']}.json").write_text(json.dumps(
            {"lesson": lesson, "problems": problems, "verdict": verdict.model_dump() if verdict else None},
            ensure_ascii=False, indent=1), "utf-8")
        self.store.set_plan_state(row["lesson"], "quarantined")
        self.log(f"Held back '{row['title']}': it could not be matched to its sources.", "warn")

    def do_media_build(self, job: dict) -> None:
        from .wikimedia import Commons
        p = job["payload"]
        lesson = p["lessonJson"]
        figs = lesson["visual"]["figures"]
        commons = Commons()
        have = {f.get("sourceUrl") for f in figs}
        for art in p["articles"]:
            try:
                for ph in commons.photos_for(art, 2):
                    if ph["page"] in have:
                        continue
                    figs.append(commons.download(ph, self.v3 / "media"))
                    have.add(ph["page"])
            except Exception as e:  # noqa: BLE001 - photos are a bonus, never a blocker
                self.log(f"Photos for '{art}' skipped: {e}")
        lesson["visual"]["figures"] = figs[:8]
        self.publish_lesson(lesson)

    # ---- writing lessons
    def publish_lesson(self, lesson: dict) -> None:
        lesson = Lesson.model_validate(lesson).model_dump(by_alias=True)
        path = self.v3 / "lessons" / f"{lesson['id']}.json"
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix(".tmp")
        tmp.write_text(json.dumps(lesson, ensure_ascii=False, indent=1), "utf-8", newline="\n")
        tmp.replace(path)
        row = self.store.plan_row(lesson["id"]) or {"module": lesson["module"], "module_title": lesson["module"],
                                                    "level": lesson["level"]}
        self.add_to_catalog(lesson["subject"], row["module"], row["module_title"], row["level"], lesson["id"])
        self.store.set_plan_state(lesson["id"], "published")
        key = "published:" + dt.date.today().isoformat()
        self.store.put(key, self.store.get(key, 0) + 1)
        self.log(f"Lesson ready: {lesson['title']}")
        self.schedule_release()

    def add_to_catalog(self, sid: str, mid: str, mtitle: str, level: str, lid: str) -> None:
        cat = self.catalog()
        subj = self.subject(sid, cat)
        mods = subj.setdefault("modules", [])
        mod = next((m for m in mods if m["id"] == mid), None)
        if mod is None:
            mod = {"id": mid, "title": mtitle, "level": level, "lessons": []}
            lv = {l["id"]: l["order"] for l in cat["levels"]}
            # keep modules grouped by level, in plan order
            idx = next((i for i, m in enumerate(mods) if lv.get(m["level"], 9) > lv.get(level, 9)), len(mods))
            mods.insert(idx, mod)
        if lid not in mod["lessons"]:
            plan_order = {r["lesson"]: r["ord"] for r in self.store.plan(sid)}
            mod["lessons"].append(lid)
            mod["lessons"].sort(key=lambda x: plan_order.get(x, 10**6))
        self.save_catalog(cat)

    def do_pack_release(self, job: dict) -> None:
        from .packs import compile_all
        from .publisher import publish
        compile_all(self.v3, self.log)
        self.log(publish(self.s, self.log))

    # ------------------------------------------------------------ owner actions
    def add_subject(self, section: str, title: str, levels: list[str], summary: str = "", urdu: str = "",
                    priority: int = 4, group: str = "") -> str:
        from .catalog import slug
        cat = self.catalog()
        sid = slug(title)[:40] or "subject"
        base, i = sid, 2
        taken = {x["id"] for x in cat["subjects"] + cat["sections"] + cat["courses"]}
        while sid in taken:
            sid, i = f"{base}-{i}", i + 1
        cat["subjects"].append({"id": sid, "section": section, "title": title, "urdu": urdu, "summary": summary,
                                "group": group, "levels": levels, "priority": priority, "enabled": True,
                                "disclaimer": "", "modules": []})
        self.save_catalog(cat)
        self.store.enqueue("source_fetch", f"src:{sid}", {"subject": sid}, priority=priority)
        return sid

    def add_book(self, path_or_url: str, subject: str | None, section: str = "css",
                 levels: list[str] | None = None) -> str:
        """Adds a book or link. With no subject, it becomes a new subject of its own."""
        if subject is None:
            title = Path(path_or_url).stem if not path_or_url.startswith("http") else path_or_url
            if path_or_url.startswith("http"):
                _, text = ingest.fetch_url(path_or_url)
                title = path_or_url.rsplit("/", 1)[-1] or path_or_url
            subject = self.add_subject(section, title.replace("_", " ")[:80], levels or ["basic", "intermediate"],
                                       summary="Made from a book added by the owner.")
        if path_or_url.startswith("http"):
            ingest.add_link(self.store, path_or_url, subject, manual=True)
        else:
            ingest.add_file(self.store, path_or_url, subject)
        subj = self.subject(subject)
        for lv in subj["levels"]:
            self.store.enqueue("syllabus_plan", f"plan:{subject}:{lv}:{len(self.store.sources(subject))}",
                               {"subject": subject, "level": lv}, priority=max(1, subj["priority"]) * 10)
        return subject


class _Later(Exception):
    def __init__(self, seconds: float, why: str):
        super().__init__(why)
        self.seconds = seconds


class _Fail(Exception):
    pass
