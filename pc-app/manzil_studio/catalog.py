"""The default catalog and conversion of 1.0 lessons.

The catalog is only a starting point written once into content/v3/catalog.json.
After that the owner changes it from the Studio (add, enable, reorder), and the
phone renders whatever the file says.
"""
from __future__ import annotations

import json
import re
from pathlib import Path

from .schemas import Catalog, Lesson

LEVELS = [
    {"id": "basic", "title": "Basic", "order": 1},
    {"id": "intermediate", "title": "Intermediate", "order": 2},
    {"id": "advanced", "title": "Advanced", "order": 3},
]
NAV_NOTE = "For study only. Not for real navigation: always use official, current publications at sea."
ORBIT_NOTE = "Open sources only. Each fact is dated; navies change, so check the date."

NAVY = [
    # id, title, urdu, levels, priority, summary, disclaimer
    ("ror", "Rules of the Road (COLREGs)", "سمندری راستے کے قواعد", ["basic", "intermediate", "advanced"], 1,
     "Steering and sailing rules, lights, shapes and sound signals, from first principles to full advanced use.", NAV_NOTE),
    ("indian-orbit", "Indian Orbit", "بھارتی بحریہ کا جائزہ", ["basic", "intermediate", "advanced"], 2,
     "Indian Navy fleet, ships, bases, commands, units, weapons and sensors, from open sources.", ORBIT_NOTE),
    ("celestial-nav", "Celestial Navigation", "فلکی جہاز رانی", ["basic", "intermediate"], 3,
     "Sextant, almanac, time and sight reduction to find a position from the sky.", NAV_NOTE),
    ("communications", "Communications", "مواصلات", ["basic", "intermediate"], 4,
     "Signal flags, phonetic alphabet, Morse, radio procedure and distress traffic.", NAV_NOTE),
    ("meteorology", "Meteorology", "موسمیات", ["basic", "intermediate"], 5,
     "Pressure, winds, fronts, monsoon and tropical cyclones for the seafarer.", ""),
    ("oceanography", "Oceanography", "سمندری علوم", ["basic", "intermediate"], 5,
     "Currents, tides, waves, layers of the sea and the Arabian Sea.", ""),
    ("maritime-law", "Maritime Laws", "بحری قوانین", ["basic", "intermediate"], 5,
     "UNCLOS zones and rights, the San Remo Manual and Pakistan's maritime law.", ""),
    ("naval-history", "Naval and PN History", "بحری اور پاک بحریہ کی تاریخ", ["basic", "intermediate"], 6,
     "Great naval battles and the history of the Pakistan Navy.", ""),
    ("maritime-strategy", "Maritime Strategy", "بحری حکمت عملی", ["basic", "intermediate"], 6,
     "Mahan, Corbett, sea control, sea denial and the Indian Ocean today.", ""),
    ("ship-construction", "Ship Construction and Stability", "جہاز سازی اور توازن", ["basic"], 7,
     "Hull parts, buoyancy, centre of gravity, metacentre and stability.", ""),
    ("marine-engineering", "Marine Engineering Basics", "بحری انجینئرنگ کی بنیادیں", ["basic"], 7,
     "Diesel, gas turbine and steam plants, propellers and ship systems.", ""),
]

CSS_COMPULSORY = [
    ("english-essay", "English Essay", "انگریزی مضمون"),
    ("precis", "English Precis and Composition", "انگریزی خلاصہ نویسی و انشا"),
    ("general-science", "General Science and Ability", "جنرل سائنس اور ذہنی صلاحیت"),
    ("current-affairs", "Current Affairs", "حالاتِ حاضرہ"),
    ("pakistan-affairs", "Pakistan Affairs", "مطالعہ پاکستان"),
    ("islamic-studies", "Islamic Studies", "اسلامیات"),
    ("comparative-religions", "Comparative Study of Major Religions", "تقابلِ ادیان"),
]
# FPSC optional subjects by group (CSS scheme). Data only: the owner can edit it in the Studio.
CSS_OPTIONAL = {
    "Group I": ["Accountancy and Auditing", "Economics", "Computer Science", "Political Science", "International Relations"],
    "Group II": ["Physics", "Chemistry", "Applied Mathematics", "Pure Mathematics", "Statistics", "Geology"],
    "Group III": ["Business Administration", "Public Administration", "Governance and Public Policies",
                  "Town Planning and Urban Management"],
    "Group IV": ["History of Pakistan and India", "Islamic History and Culture", "British History",
                 "European History", "History of USA"],
    "Group V": ["Gender Studies", "Environmental Sciences", "Agriculture and Forestry", "Botany", "Zoology",
                "English Literature", "Urdu Literature"],
    "Group VI": ["Law", "Constitutional Law", "International Law", "Muslim Law and Jurisprudence",
                 "Mercantile Law", "Criminology", "Philosophy"],
    "Group VII": ["Journalism and Mass Communication", "Psychology", "Geography", "Sociology", "Anthropology",
                  "Punjabi", "Sindhi", "Pashto", "Balochi", "Persian", "Arabic"],
}
OWNER_OPTIONALS = {"Economics", "Governance and Public Policies", "History of Pakistan and India", "Urdu Literature",
                   "Philosophy", "Geography", "Psychology", "Physics"}
OLD_SUBJECT = {"Pakistan Affairs": "pakistan-affairs", "English Precis and Composition": "precis",
               "General Science and Ability": "general-science", "Islamic Studies": "islamic-studies",
               "Current Affairs": "current-affairs", "English Essay": "english-essay"}


def slug(s: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", s.lower()).strip("-")[:60]


def default_catalog() -> dict:
    sections = [
        {"id": "css", "title": "CSS", "urdu": "سی ایس ایس", "order": 1, "accent": "#144D36",
         "summary": "FPSC Central Superior Services exam preparation."},
        {"id": "navy", "title": "Navy", "urdu": "بحریہ", "order": 2, "accent": "#1B3A5C",
         "summary": "Professional and navigation subjects for naval study."},
    ]
    subjects = []
    for i, (sid, title, urdu) in enumerate(CSS_COMPULSORY):
        subjects.append({"id": sid, "section": "css", "title": title, "urdu": urdu, "group": "Compulsory",
                         "levels": ["basic", "intermediate", "advanced"], "priority": 3,
                         "enabled": sid != "comparative-religions"})
    for group, names in CSS_OPTIONAL.items():
        for name in names:
            subjects.append({"id": "opt-" + slug(name), "section": "css", "title": name,
                             "group": f"Optional: {group}", "levels": ["basic", "intermediate", "advanced"],
                             "priority": 6, "enabled": name in OWNER_OPTIONALS})
    for sid, title, urdu, levels, prio, summary, note in NAVY:
        subjects.append({"id": sid, "section": "navy", "title": title, "urdu": urdu, "levels": levels,
                         "priority": prio, "summary": summary, "disclaimer": note})
    css_core = [s for s, _, _ in CSS_COMPULSORY if s != "comparative-religions"]
    courses = [
        {"id": "c150", "section": "css", "title": "150 days", "subtitle": "1 hour a day", "kind": "fixed",
         "subjects": css_core, "days": 150, "lessonsPerDay": 5,
         "plan": {"lessons": 35, "revision": 10, "games": 10, "news": 5}, "writingEvery": 7, "order": 1},
        {"id": "c100", "section": "css", "title": "100 days", "subtitle": "2 hours a day", "kind": "fixed",
         "subjects": css_core, "days": 100, "lessonsPerDay": 10,
         "plan": {"lessons": 70, "revision": 20, "games": 20, "news": 10}, "writingEvery": 4, "order": 2},
        {"id": "c365", "section": "css", "title": "365 days", "subtitle": "20-30 minutes a day", "kind": "fixed",
         "subjects": css_core, "days": 365, "lessonsPerDay": 2,
         "plan": {"lessons": 15, "revision": 5, "games": 3, "news": 2}, "writingEvery": 7, "order": 3},
        {"id": "navy-ladder", "section": "navy", "title": "Basic to Advanced", "subtitle": "Every Navy subject, level by level",
         "kind": "ladder", "days": 120, "lessonsPerDay": 3, "plan": {"lessons": 25, "revision": 10, "games": 10, "news": 0},
         "order": 1},
        {"id": "navy-ror", "section": "navy", "title": "ROR: Basic to Full Advanced", "subtitle": "Lights, shapes, sounds and rules",
         "kind": "ladder", "subjects": ["ror"], "days": 60, "lessonsPerDay": 2,
         "plan": {"lessons": 15, "revision": 5, "games": 10, "news": 0}, "order": 2},
        {"id": "navy-orbit", "section": "navy", "title": "Indian Orbit: Basic to Full Advanced",
         "subtitle": "Fleet, bases, weapons and sensors", "kind": "ladder", "subjects": ["indian-orbit"], "days": 60,
         "lessonsPerDay": 2, "plan": {"lessons": 15, "revision": 5, "games": 10, "news": 0}, "order": 3},
        {"id": "navy-indepth", "section": "navy", "title": "In-Depth", "subtitle": "Every lesson with Go deeper, 1 hour a day",
         "kind": "fixed", "days": 180, "lessonsPerDay": 4, "plan": {"lessons": 40, "revision": 10, "games": 10, "news": 0},
         "order": 4},
        {"id": "navy-daily", "section": "navy", "title": "Daily Revision", "subtitle": "15 minutes of what is due",
         "kind": "revision", "days": 365, "lessonsPerDay": 0, "plan": {"lessons": 0, "revision": 10, "games": 5, "news": 0},
         "order": 5},
        {"id": "navy-pretest", "section": "navy", "title": "Revision Before a Test", "subtitle": "7 days: mixed recall and mocks",
         "kind": "revision", "days": 7, "lessonsPerDay": 0, "plan": {"lessons": 0, "revision": 30, "games": 15, "news": 0},
         "order": 6},
        {"id": "navy-weekly", "section": "navy", "title": "Weekly Course", "subtitle": "One subject a day, test on day 7",
         "kind": "cycle", "days": 7, "lessonsPerDay": 2, "plan": {"lessons": 15, "revision": 10, "games": 5, "news": 0},
         "order": 7},
        {"id": "navy-monthly", "section": "navy", "title": "Monthly Course", "subtitle": "30 days across every subject",
         "kind": "cycle", "days": 30, "lessonsPerDay": 2, "plan": {"lessons": 15, "revision": 10, "games": 5, "news": 0},
         "order": 8},
    ]
    cat = {"schema": 3, "sections": sections, "levels": LEVELS, "subjects": subjects, "courses": courses}
    return normalise(cat)


def normalise(cat: dict) -> dict:
    """Validates and fills every default, so the file always has every field."""
    return Catalog.model_validate(cat).model_dump(by_alias=True)


# ---------------------------------------------------------------- 1.0 lessons
def convert_old_lesson(d: dict) -> dict:
    """Turns a 1.0 step-list lesson into the 9-step v3 shape (same facts, new layout)."""
    steps = {s["type"]: s for s in d["steps"]}
    subject = OLD_SUBJECT.get(d.get("subject", ""), slug(d.get("subject", "general")) or "general")
    figures = []
    if "timeline" in steps:
        items = steps["timeline"].get("items", [])
        figures.append({"kind": "timeline", "caption": steps["timeline"].get("title") or "Timeline",
                        "spec": {"items": [{"date": str(i.get("year", i.get("date", ""))), "text": i.get("text", i.get("event", ""))}
                                           for i in items]}})
    figures.append({"kind": "table", "caption": "Key points",
                    "spec": {"rows": [[p] for p in steps.get("summary", {}).get("points", [])]}})
    order = steps.get("order", {})
    activity = ({"kind": "order", "prompt": order.get("prompt", "Put these in order."), "items": order.get("items", [])}
                if len(order.get("items", [])) >= 3 else
                {"kind": "gap", "prompt": "Fill the gap.", "text": "This lesson is about ___.", "answers": [d["title"]]})
    quiz = steps.get("quiz", {}).get("questions", [])
    recall = steps.get("recall", {})
    lesson = {
        "schema": 3, "id": d["id"], "subject": subject, "module": f"{subject}-basics", "level": "basic",
        "title": d["title"], "minutes": d.get("minutes", 6),
        "goal": steps.get("goal", {}).get("body", d["title"]),
        "recall": [{"prompt": recall.get("prompt", "What do you already know?"),
                    "answer": recall.get("answer", "Think first, then read on.")}],
        "idea": steps.get("idea", {}).get("body", ""),
        "visual": {"layout": "carousel", "figures": figures},
        "activity": activity,
        "example": steps.get("example", {}).get("body", ""),
        "quiz": [{"q": q["q"], "options": q["options"], "answer": q["answer"], "why": q.get("why", "")} for q in quiz],
        "summary": steps.get("summary", {}).get("points", []),
        "sources": [{"id": f"old:{d['id']}:{i}", "title": s.get("title", s.get("name", "Source")), "url": s.get("url", "")}
                    for i, s in enumerate(steps.get("sources", {}).get("items", []))],
        "deeper": steps.get("deeper", {}).get("body", ""),
        "examQuestion": steps.get("deeper", {}).get("cssQuestion", ""),
        "glossary": [{"word": g["word"], "urdu": g.get("urdu", ""), "meaning": g.get("meaning", "")}
                     for g in d.get("glossary", [])],
    }
    return Lesson.model_validate(lesson).model_dump(by_alias=True, exclude_defaults=False)


def seed_v3(content_dir: Path) -> list[str]:
    """Writes the default catalog and converts 1.0 lessons, once. Returns notes."""
    v3 = content_dir / "v3"
    notes = []
    (v3 / "lessons").mkdir(parents=True, exist_ok=True)
    cat_file = v3 / "catalog.json"
    if not cat_file.is_file():
        cat = default_catalog()
        cat_file.write_text(json.dumps(cat, ensure_ascii=False, indent=1), "utf-8", newline="\n")
        notes.append("Catalog created.")
    cat = json.loads(cat_file.read_text("utf-8"))
    subs = {s["id"]: s for s in cat["subjects"]}
    for f in sorted((content_dir / "lessons").glob("l*.json")):
        out = v3 / "lessons" / f.name
        if out.is_file():
            continue
        try:
            lesson = convert_old_lesson(json.loads(f.read_text("utf-8")))
        except Exception as e:  # noqa: BLE001
            notes.append(f"{f.name} not converted: {e}")
            continue
        out.write_text(json.dumps(lesson, ensure_ascii=False, indent=1), "utf-8", newline="\n")
        s = subs.get(lesson["subject"])
        if s is not None:
            mods = s.setdefault("modules", [])
            mod = next((m for m in mods if m["id"] == lesson["module"]), None)
            if mod is None:
                mod = {"id": lesson["module"], "title": "Foundations", "level": "basic", "lessons": []}
                mods.insert(0, mod)
            if lesson["id"] not in mod["lessons"]:
                mod["lessons"].append(lesson["id"])
        notes.append(f"{f.name} converted.")
    cat_file.write_text(json.dumps(normalise(cat), ensure_ascii=False, indent=1), "utf-8", newline="\n")
    return notes
