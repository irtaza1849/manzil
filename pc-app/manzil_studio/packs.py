"""Deterministic game pack compilers.

Packs are rebuilt from published lessons and fixed rule tables every release.
Same input gives the same output (seeded), so the manifest only changes when
the content really changed. Levels 1-10 by default; packs grow past 10 when
enough advanced items exist.
"""
from __future__ import annotations

import hashlib
import json
import random
from pathlib import Path

from . import colregs
from .schemas import Dictionary, GamePack

LEVEL_BAND = {"basic": (1, 4), "intermediate": (4, 7), "advanced": (7, 10)}

# Hand-written, original examples (logic, not facts), so no source is needed.
FALLACIES = [
    ("Ad hominem", "Attacking the person instead of the argument.",
     "His plan for water storage is wrong because he failed his own exams."),
    ("Straw man", "Twisting the other side's view into a weaker one, then attacking that.",
     "They want better tax collection, so they want to tax every poor family into ruin."),
    ("False dilemma", "Offering only two choices when more exist.",
     "Either we build this dam now or Pakistan will have no water at all."),
    ("Hasty generalisation", "A broad conclusion from too few cases.",
     "Two of my friends failed the exam after using that book, so the book makes everyone fail."),
    ("Slippery slope", "Claiming one step must lead to a chain of extreme results without showing why.",
     "If we allow one more holiday, soon nobody will ever come to work."),
    ("Appeal to authority", "Treating a claim as true only because a famous person said it, outside their field.",
     "A famous cricketer says this medicine works, so it must work."),
    ("Post hoc", "Assuming that because B followed A, A caused B.",
     "Exports rose after the new logo was adopted, so the logo raised exports."),
    ("Circular reasoning", "The conclusion is used as its own proof.",
     "This newspaper is reliable because it says it is reliable."),
    ("Bandwagon", "Something is true or good because many people believe or do it.",
     "Everyone is buying this phone, so it must be the best one."),
    ("Red herring", "Changing the subject to distract from the real issue.",
     "Why discuss school dropout rates when the cricket team lost again?"),
    ("Appeal to emotion", "Using feelings instead of evidence to win the point.",
     "Think of the crying children: you must agree with my budget figures."),
    ("Tu quoque", "Rejecting criticism because the critic does the same thing.",
     "You say I waste electricity, but your fan was on all night."),
    ("Equivocation", "Using one word in two different senses in the same argument.",
     "A feather is light; what is light cannot be dark; so a feather cannot be dark."),
    ("Composition", "Assuming what is true of the parts is true of the whole.",
     "Each player is excellent, so the team must be excellent."),
    ("Unstated assumption", "The argument depends on a premise it never states or proves.",
     "Our city has more police, so crime will fall. (Assumes more police always means less crime.)"),
    ("Cherry-picking", "Choosing only the evidence that supports the claim.",
     "The policy works: look at these three districts (ignoring the twelve where it failed)."),
]

# UNCLOS 1982 articles (checked against the UN text in the tests).
TREATY = [
    ("UNCLOS Article 3", "Territorial sea: breadth up to 12 nautical miles from the baselines"),
    ("UNCLOS Article 17", "Right of innocent passage through the territorial sea"),
    ("UNCLOS Article 33", "Contiguous zone: may not extend beyond 24 nautical miles from the baselines"),
    ("UNCLOS Article 38", "Right of transit passage through straits used for international navigation"),
    ("UNCLOS Article 57", "Exclusive economic zone: not beyond 200 nautical miles from the baselines"),
    ("UNCLOS Article 76", "Definition of the continental shelf"),
    ("UNCLOS Article 87", "Freedom of the high seas"),
    ("UNCLOS Article 101", "Definition of piracy"),
]

# Beaufort scale, mean wind in knots (WMO).
BEAUFORT = [(0, "Calm", "less than 1"), (1, "Light air", "1-3"), (2, "Light breeze", "4-6"),
            (3, "Gentle breeze", "7-10"), (4, "Moderate breeze", "11-16"), (5, "Fresh breeze", "17-21"),
            (6, "Strong breeze", "22-27"), (7, "Near gale", "28-33"), (8, "Gale", "34-40"),
            (9, "Strong gale", "41-47"), (10, "Storm", "48-55"), (11, "Violent storm", "56-63"),
            (12, "Hurricane force", "64 or more")]


def ror_vocabulary() -> tuple[list[str], list[str]]:
    return [v["id"] for v in colregs.VESSELS], [s["id"] for s in colregs.SIGNALS]


def _rng(name: str) -> random.Random:
    return random.Random(int(hashlib.sha256(name.encode()).hexdigest()[:12], 16))


def _distractors(rng: random.Random, right: str, pool: list[str], n: int) -> list[str]:
    others = sorted({p for p in pool if p != right})
    rng.shuffle(others)
    opts = others[:n] + [right]
    rng.shuffle(opts)
    return opts


def _lvl(level: str, i: int) -> int:
    lo, hi = LEVEL_BAND.get(level, (1, 10))
    return lo + (i % (hi - lo + 1))


def load_lessons(v3: Path) -> list[dict]:
    cat = json.loads((v3 / "catalog.json").read_text("utf-8"))
    subj_section = {s["id"]: s["section"] for s in cat["subjects"]}
    out = []
    for f in sorted((v3 / "lessons").glob("*.json")):
        d = json.loads(f.read_text("utf-8"))
        d["_section"] = subj_section.get(d["subject"], "css")
        out.append(d)
    return out


# ---------------------------------------------------------------- compilers
def pack_nightwatch() -> dict:
    """Lights-only identification and give-way decisions. All answers computed from the rule table."""
    rng = _rng("nightwatch")
    items = []
    names = [v["name"] for v in colregs.VESSELS if v["lights"]]
    bearings = [(0, 1, 3), (45, 2, 5), (90, 3, 6), (180, 2, 6), (270, 3, 6), (135, 5, 8), (315, 5, 8), (20, 7, 10)]
    for v in colregs.VESSELS:
        for rel, lo, hi in bearings:
            seen = colregs.visible(v, rel)
            if not seen:
                continue
            same = [w["name"] for w in colregs.VESSELS
                    if colregs.describe(colregs.visible(w, rel)) == colregs.describe(seen)]
            if len(same) > 1 and lo < 7:
                continue    # ambiguous by lights alone: only used at the hardest levels, with all answers accepted
            pool = [n for n in names if n not in same]
            items.append({"id": f"nw-{v['id']}-{rel}", "level": rng.randint(lo, hi),
                          "prompt": f"At night you see: {colregs.describe(seen)}. What is it?",
                          "answer": v["name"], "options": _distractors(rng, v["name"], pool, 3),
                          "data": {"vessel": v["id"], "rel": rel, "aspect": colregs.aspect_name(rel),
                                   "accept": same, "rule": v["rule"],
                                   "why": f"You were looking at her {colregs.aspect_name(rel)}. {v['name']}: {v['rule']}."},
                          "source": "COLREGs " + v["rule"]})
    for s in colregs.SITUATIONS:
        items.append({"id": f"nw-sit-{s['id']}", "level": 4, "prompt": f"Situation: {s['id']}. What must be done?",
                      "answer": s["action"], "options": _distractors(rng, s["action"],
                                                                     [x["action"] for x in colregs.SITUATIONS], 2),
                      "data": {"situation": s["id"]}, "source": "COLREGs Rule " + s["rule"]})
    for own, others in colregs.GIVES_WAY_TO.items():
        for o in others:
            items.append({"id": f"nw-r18-{own}-{o}", "level": 6,
                          "prompt": f"A {own} vessel meets a vessel that is {o.upper() if len(o) == 3 else o}. Who keeps out of the way?",
                          "answer": f"The {own} vessel", "options": [f"The {own} vessel", f"The {o} vessel", "Neither"],
                          "data": {"own": own, "other": o}, "source": "COLREGs Rule 18"})
    return {"game": "nightwatch", "section": "navy", "title": "Bridge Lights Night-Watch", "items": items}


def pack_dayshape() -> dict:
    rng = _rng("dayshape")
    items = []
    shape_words = {v["id"]: " over ".join(v["shapes"]) for v in colregs.VESSELS if v["shapes"]}
    pool = sorted(set(shape_words.values()))
    for i, (vid, words) in enumerate(sorted(shape_words.items())):
        v = colregs.vessel(vid)
        items.append({"id": f"ds-{vid}", "level": 1 + i % 5, "prompt": f"Which day shape shows: {v['name']}?",
                      "answer": words, "options": _distractors(rng, words, pool, 3),
                      "data": {"vessel": vid, "shapes": v["shapes"]}, "source": "COLREGs " + v["rule"]})
    meanings = [s["meaning"] for s in colregs.SIGNALS]
    for i, s in enumerate(colregs.SIGNALS):
        items.append({"id": f"snd-{s['id']}", "level": 3 + i % 8, "prompt": "What does this signal mean?",
                      "answer": s["meaning"], "options": _distractors(rng, s["meaning"], meanings, 3),
                      "data": {"pattern": s["pattern"], "signal": s["id"]}, "source": "COLREGs " + s["rule"]})
    return {"game": "dayshape", "section": "navy", "title": "Day-Shape and Whistle Decoder", "items": items}


def pack_navmath() -> dict:
    """Speed-time-distance, percentages, ratios and relative motion with checked answers."""
    rng = _rng("navmath")
    items = []
    for lvl in range(1, 11):
        for k in range(24):
            kind = ["pct", "ratio", "std", "std", "eta", "closing"][k % 6] if lvl > 2 else ["pct", "ratio"][k % 2]
            if kind == "pct":
                base = rng.choice([40, 60, 80, 120, 150, 200, 250, 400, 640, 900]) * (1 + lvl // 4)
                p = rng.choice([5, 10, 15, 20, 25, 30, 40, 75])
                ans = base * p / 100
                prompt = f"What is {p}% of {base}?"
            elif kind == "ratio":
                a, b = rng.randint(1, 4 + lvl), rng.randint(1, 4 + lvl)
                total = (a + b) * rng.randint(2, 10 + lvl)
                ans = total * a / (a + b)
                prompt = f"Share {total} in the ratio {a}:{b}. How much is the first part?"
            elif kind == "std":
                speed = rng.choice([6, 8, 10, 12, 15, 18, 20, 24, 30])
                mins = rng.choice([15, 20, 30, 45, 60, 90, 120]) if lvl > 5 else 60 * rng.randint(1, 4)
                ans = speed * mins / 60
                prompt = f"A ship makes {speed} knots for {mins} minutes. How many nautical miles does it cover?"
            elif kind == "eta":
                speed = rng.choice([10, 12, 15, 16, 20])
                dist = speed * rng.choice([0.5, 1, 1.5, 2, 2.5, 3])
                ans = dist / speed * 60
                prompt = f"How many minutes to steam {dist:g} nautical miles at {speed} knots?"
            else:
                s1, s2 = rng.choice([10, 12, 15]), rng.choice([8, 10, 14, 18])
                rng_nm = rng.choice([6, 9, 11, 13, 16])
                ans = rng_nm / (s1 + s2) * 60
                prompt = f"Two ships head straight at each other at {s1} and {s2} knots, {rng_nm} miles apart. Minutes until they meet?"
            ans = round(ans, 1)
            items.append({"id": f"nm-{lvl}-{k}", "level": lvl, "prompt": prompt, "answer": f"{ans:g}",
                          "data": {"kind": kind, "tolerance": 0.1 if lvl < 8 else 0.5,
                                   "seconds": max(6, 22 - 2 * lvl)}})
    return {"game": "navmath", "section": "all", "title": "Mental Maths and Nav-Math Sprint", "items": items}


def pack_fallacy() -> dict:
    rng = _rng("fallacy")
    names = [f[0] for f in FALLACIES]
    items = []
    for i, (name, rule, ex) in enumerate(FALLACIES):
        items.append({"id": f"fa-{i}", "level": 1 + i % 4, "prompt": f"Which flaw is this? \"{ex}\"", "answer": name,
                      "options": _distractors(rng, name, names, 3), "data": {"explain": rule}})
        items.append({"id": f"fd-{i}", "level": 5 + i % 6, "prompt": f"Which flaw matches: {rule}", "answer": name,
                      "options": _distractors(rng, name, names, 4), "data": {"example": ex}})
    return {"game": "fallacy", "section": "css", "title": "Argument and Fallacy Surgeon", "items": items}


def pack_timeline(lessons: list[dict]) -> dict:
    items = []
    for d in lessons:
        for fi, f in enumerate(d["visual"]["figures"]):
            if f["kind"] != "timeline":
                continue
            ev = [e for e in f["spec"].get("items", []) if e.get("date") and e.get("text")]
            for size in (3, 4, 6):
                if len(ev) >= size:
                    pick = ev[:size]
                    items.append({"id": f"tl-{d['id']}-{fi}-{size}", "level": {3: 1, 4: 4, 6: 7}[size] + (2 if d["level"] == "advanced" else 0),
                                  "prompt": f"Put in order ({d['title']})",
                                  "order": [f"{e['text']}" for e in pick],
                                  "data": {"dates": [e["date"] for e in pick]}, "lesson": d["id"]})
        if d["activity"]["kind"] == "order":
            items.append({"id": f"tl-{d['id']}-act", "level": _lvl(d["level"], 0), "prompt": d["activity"]["prompt"],
                          "order": d["activity"]["items"], "lesson": d["id"]})
    return {"game": "timeline", "section": "all", "title": "Timeline Weaver", "items": items}


def pack_lexicon(lessons: list[dict], vocab: list[dict]) -> dict:
    rng = _rng("lexicon")
    words = {}
    for v in vocab:
        words[v["word"].lower()] = {"word": v["word"], "meaning": v.get("meaning", ""), "urdu": v.get("urdu", ""),
                                    "level": 1 + (len(v["word"]) % 5), "lesson": ""}
    for d in lessons:
        for i, g in enumerate(d.get("glossary", [])):
            words.setdefault(g["word"].lower(), {"word": g["word"], "meaning": g["meaning"], "urdu": g.get("urdu", ""),
                                                 "level": _lvl(d["level"], i), "lesson": d["id"]})
    meanings = [w["meaning"] for w in words.values() if w["meaning"]]
    items = []
    for key, w in sorted(words.items()):
        if not w["meaning"]:
            continue
        items.append({"id": f"lx-{hashlib.sha1(key.encode()).hexdigest()[:10]}", "level": w["level"],
                      "prompt": w["word"], "answer": w["meaning"], "options": _distractors(rng, w["meaning"], meanings, 3),
                      "data": {"urdu": w["urdu"]}, "lesson": w["lesson"]})
    return {"game": "lexicon", "section": "all", "title": "Word and Lexicon Builder", "items": items}


def pack_palace(lessons: list[dict]) -> dict:
    items = [{"id": f"mp-{d['id']}", "level": _lvl(d["level"], len(d["summary"])), "prompt": d["title"],
              "order": d["summary"][:7], "lesson": d["id"]} for d in lessons if len(d["summary"]) >= 3]
    return {"game": "palace", "section": "all", "title": "Memory Palace Architect", "items": items}


def pack_precis(lessons: list[dict]) -> dict:
    rng = _rng("precis")
    pool = [d["summary"][0] for d in lessons if d["summary"]]
    items = []
    for d in lessons:
        if not d["summary"] or len(d["idea"].split()) < 60:
            continue
        right = d["summary"][0]
        words = len(d["idea"].split())
        items.append({"id": f"pc-{d['id']}", "level": _lvl(d["level"], words), "prompt": d["idea"],
                      "answer": right, "options": _distractors(rng, right, pool, 3),
                      "data": {"budget": max(12, words // 3), "title": d["title"]}, "lesson": d["id"]})
    return {"game": "precis", "section": "css", "title": "Precis Condenser", "items": items}


def _quiz_items(lessons: list[dict], prefix: str, keep) -> list[dict]:
    out = []
    for d in lessons:
        if not keep(d):
            continue
        for i, q in enumerate(d["quiz"]):
            out.append({"id": f"{prefix}-{d['id']}-{i}", "level": _lvl(d["level"], i), "prompt": q["q"],
                        "answer": q["options"][q["answer"]], "options": q["options"],
                        "data": {"why": q.get("why", ""), "title": d["title"], "section": d["_section"]},
                        "lesson": d["id"]})
    return out


def pack_treaty(lessons: list[dict]) -> dict:
    rng = _rng("treaty")
    texts = [t[1] for t in TREATY]
    items = [{"id": f"tr-{i}", "level": 2 + i % 6, "prompt": art, "answer": text,
              "options": _distractors(rng, text, texts, 3), "source": "UNCLOS 1982 (United Nations)"}
             for i, (art, text) in enumerate(TREATY)]
    items += _quiz_items(lessons, "trq", lambda d: d["subject"] in ("maritime-law", "pakistan-affairs", "opt-constitutional-law",
                                                                   "opt-international-law", "opt-law"))
    return {"game": "treaty", "section": "all", "title": "Treaty and Clause Matcher", "items": items}


def pack_hydromet(lessons: list[dict]) -> dict:
    rng = _rng("hydromet")
    names = [b[1] for b in BEAUFORT]
    items = [{"id": f"bf-{f}", "level": 1 + f % 6, "prompt": f"Beaufort force {f}: mean wind {kn} knots. Its name?",
              "answer": name, "options": _distractors(rng, name, names, 3), "source": "WMO Beaufort scale"}
             for f, name, kn in BEAUFORT]
    items.append({"id": "bb-law", "level": 3, "prompt": "Northern Hemisphere: you stand with your back to the wind. Where is low pressure?",
                  "answer": "On your left", "options": ["On your left", "On your right", "Straight ahead", "Behind you"],
                  "source": "Buys Ballot's law"})
    items += _quiz_items(lessons, "hm", lambda d: d["subject"] in ("meteorology", "oceanography"))
    return {"game": "hydromet", "section": "navy", "title": "Hydro-Met and Chart Triage", "items": items}


def pack_spotter(lessons: list[dict]) -> dict:
    rng = _rng("spotter")
    photos = []
    for d in lessons:
        if d["subject"] != "indian-orbit":
            continue
        for f in d["visual"]["figures"]:
            if f["kind"] == "image":
                photos.append((d, f))
    captions = [f["caption"] for _, f in photos]
    items = [{"id": f"sp-{hashlib.sha1(f['image'].encode()).hexdigest()[:10]}", "level": _lvl(d["level"], i),
              "prompt": "What is shown?", "answer": f["caption"], "options": _distractors(rng, f["caption"], captions, 3),
              "data": {"image": f["image"], "credit": f["credit"], "licence": f["licence"]}, "lesson": d["id"]}
             for i, (d, f) in enumerate(photos) if len(captions) >= 4]
    items += _quiz_items(lessons, "spq", lambda d: d["subject"] == "indian-orbit")
    return {"game": "spotter", "section": "navy", "title": "Hull and Sensor Spotter", "items": items}


def pack_rapidfire(lessons: list[dict]) -> dict:
    return {"game": "rapidfire", "section": "all", "title": "Cross-Exam Rapid Fire",
            "items": _quiz_items(lessons, "rf", lambda d: True)}


def _finish(p: dict) -> dict:
    top = max([i["level"] for i in p["items"]] + [10])
    p["maxLevel"] = top
    p["schema"] = 3
    return GamePack.model_validate(p).model_dump(by_alias=True)


def compile_all(v3: Path, log=lambda m: None) -> list[str]:
    lessons = load_lessons(v3)
    vocab_file = v3.parent / "vocab.json"
    if not vocab_file.is_file():                 # never publish a smaller word game by mistake
        raise FileNotFoundError(f"{vocab_file} is missing, so the word game cannot be built.")
    vocab = json.loads(vocab_file.read_text("utf-8"))
    if isinstance(vocab, dict):
        vocab = vocab.get("words", [])
    packs = [pack_timeline(lessons), pack_lexicon(lessons, vocab), pack_navmath(), pack_palace(lessons),
             pack_nightwatch(), pack_dayshape(), pack_spotter(lessons), pack_precis(lessons), pack_fallacy(),
             pack_treaty(lessons), pack_hydromet(lessons), pack_rapidfire(lessons)]
    out_dir = v3 / "packs"
    out_dir.mkdir(exist_ok=True)
    written = []
    for p in packs:
        data = _finish(p)
        _write(out_dir / f"{data['game']}.json", data)
        written.append(f"{data['game']}: {len(data['items'])}")
    _write(v3 / "colregs.json", colregs.table())
    words = {}
    for d in lessons:
        for g in d.get("glossary", []):
            words.setdefault(g["word"].lower(), g)
    for v in vocab:
        words.setdefault(v["word"].lower(), {"word": v["word"], "urdu": v.get("urdu", ""), "meaning": v.get("meaning", "")})
    dic = Dictionary.model_validate({"schema": 3, "words": sorted(words.values(), key=lambda g: g["word"].lower())})
    _write(v3 / "dictionary.json", dic.model_dump(by_alias=True))
    log("Game packs: " + ", ".join(written))
    return written


def _write(path: Path, data: dict) -> None:
    text = json.dumps(data, ensure_ascii=False, indent=0, sort_keys=False)
    if path.is_file() and path.read_bytes() == text.encode("utf-8"):   # bytes: line endings count
        return
    tmp = path.with_suffix(".tmp")
    tmp.write_text(text, "utf-8", newline="\n")
    tmp.replace(path)
