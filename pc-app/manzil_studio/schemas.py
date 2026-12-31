"""Data shapes shared by Manzil Studio and the phone app.

Everything the phone shows is data described here: sections, subjects,
levels, courses, lessons, visuals and game packs. Adding a subject or a
course means writing data that matches these models, never changing code.
"""
from __future__ import annotations

import re
from typing import Annotated, Literal, Union

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

SCHEMA_VERSION = 3
ID = Annotated[str, Field(pattern=r"^[a-z0-9][a-z0-9_-]{1,63}$")]


class Strict(BaseModel):
    model_config = ConfigDict(extra="forbid")


# ---------------------------------------------------------------- catalog
class Level(Strict):
    id: ID
    title: str
    order: int = 0


class Subject(Strict):
    id: ID
    section: ID
    title: str
    urdu: str = ""
    summary: str = ""
    group: str = ""                     # e.g. "Compulsory", "Optional: Group I"
    levels: list[ID]                    # e.g. ["basic", "intermediate", "advanced"]
    priority: int = 5                   # 1 = highest; drives Studio's work order
    enabled: bool = True
    disclaimer: str = ""                # e.g. navigation "study only" note
    modules: list["Module"] = []


class Module(Strict):
    id: ID
    title: str
    level: ID
    lessons: list[ID] = []


class Section(Strict):
    id: ID
    title: str
    urdu: str = ""
    summary: str = ""
    order: int = 0
    accent: str = "#144D36"


class DayPlan(Strict):
    lessons: int = 35
    revision: int = 10
    games: int = 10
    news: int = 5


class Course(Strict):
    """A study track. kind decides how the phone picks each day's work.

    fixed     - syllabus in order, lessonsPerDay a day, for `days` days
    revision  - due revision items only (daily revision, pre-test)
    cycle     - repeats over subjects every `days` days (weekly, monthly)
    ladder    - basic -> advanced across one or more subjects
    """
    id: ID
    section: ID
    title: str
    subtitle: str = ""
    kind: Literal["fixed", "revision", "cycle", "ladder"] = "fixed"
    subjects: list[ID] = []             # empty = every subject in the section
    levels: list[ID] = []               # empty = every level
    days: int = Field(ge=1, le=1000)
    lessonsPerDay: int = Field(ge=0, le=40)
    plan: DayPlan = DayPlan()
    writingEvery: int = 0               # 0 = no writing days
    order: int = 0


class Catalog(Strict):
    schema_: int = Field(SCHEMA_VERSION, alias="schema")
    sections: list[Section]
    levels: list[Level]
    subjects: list[Subject]
    courses: list[Course]

    model_config = ConfigDict(extra="forbid", populate_by_name=True)

    @model_validator(mode="after")
    def _links(self):
        secs = {s.id for s in self.sections}
        lvls = {l.id for l in self.levels}
        subs = {s.id: s for s in self.subjects}
        for s in self.subjects:
            if s.section not in secs:
                raise ValueError(f"subject {s.id}: unknown section {s.section}")
            for lv in s.levels:
                if lv not in lvls:
                    raise ValueError(f"subject {s.id}: unknown level {lv}")
            for m in s.modules:
                if m.level not in s.levels:
                    raise ValueError(f"module {m.id}: level {m.level} not in subject")
        for c in self.courses:
            if c.section not in secs:
                raise ValueError(f"course {c.id}: unknown section {c.section}")
            for sid in c.subjects:
                if sid not in subs:
                    raise ValueError(f"course {c.id}: unknown subject {sid}")
                if subs[sid].section != c.section:
                    raise ValueError(f"course {c.id}: subject {sid} is in another section")
        ids = [x.id for x in self.sections] + [x.id for x in self.subjects] + [x.id for x in self.courses]
        if len(ids) != len(set(ids)):
            raise ValueError("ids must be unique across sections, subjects and courses")
        return self


# ---------------------------------------------------------------- visuals
class Figure(Strict):
    """One picture. kind=image uses a file; others are drawn on the phone."""
    kind: Literal["image", "colregs", "dayshape", "signal", "table", "chart", "timeline"]
    caption: str
    image: str = ""                      # media path, for kind=image
    credit: str = ""                     # required for images
    licence: str = ""
    sourceUrl: str = ""
    spec: dict = {}                      # drawing data for drawn kinds

    @model_validator(mode="after")
    def _image_needs_credit(self):
        if self.kind == "image" and not (self.image and self.credit and self.licence):
            raise ValueError("image figures need image, credit and licence")
        return self


class VisualSpec(Strict):
    layout: Literal["carousel", "compare", "single"] = "carousel"
    figures: list[Figure] = Field(min_length=1)


# ---------------------------------------------------------------- lessons
class GlossaryEntry(Strict):
    word: str
    urdu: str
    roman: str = ""                       # transliteration
    meaning: str
    context: str = ""


class Question(Strict):
    q: str
    options: list[str] = Field(min_length=2, max_length=6)
    answer: int
    why: str = ""

    @model_validator(mode="after")
    def _answer_in_range(self):
        if not 0 <= self.answer < len(self.options):
            raise ValueError("answer index out of range")
        if len(set(o.strip().lower() for o in self.options)) != len(self.options):
            raise ValueError("options must differ")
        return self


class Recall(Strict):
    prompt: str
    answer: str


class Activity(Strict):
    kind: Literal["order", "match", "label", "gap", "fix"]
    prompt: str
    items: list[str] = []                 # order: correct order; match: left side
    pairs: list[str] = []                 # match: right side, same order as items
    text: str = ""                        # gap/fix: sentence; gaps marked ___
    answers: list[str] = []               # gap: words; fix: corrected sentence
    figure: Figure | None = None          # label: picture with labels in spec

    @model_validator(mode="after")
    def _shape(self):
        k = self.kind
        if k == "order" and len(self.items) < 3:
            raise ValueError("order needs 3+ items")
        if k == "match" and (len(self.items) < 2 or len(self.items) != len(self.pairs)):
            raise ValueError("match needs equal items and pairs")
        if k == "gap" and (self.text.count("___") == 0 or self.text.count("___") != len(self.answers)):
            raise ValueError("gap needs one answer per ___")
        if k == "fix" and not (self.text and self.answers):
            raise ValueError("fix needs text and the corrected answer")
        if k == "label" and not (self.figure and self.items):
            raise ValueError("label needs a figure and items")
        return self


class SourceRef(Strict):
    id: str                               # id of an allowlisted source chunk
    title: str
    url: str = ""


class Lesson(Strict):
    """A 5-8 minute lesson. The nine steps are fixed and always in this order."""
    schema_: int = Field(SCHEMA_VERSION, alias="schema")
    id: ID
    subject: ID
    module: ID
    level: ID
    title: str
    minutes: int = Field(6, ge=3, le=10)
    goal: str
    recall: list[Recall] = Field(min_length=1, max_length=4)
    idea: str
    visual: VisualSpec
    activity: Activity
    example: str                           # Pakistani example
    quiz: list[Question] = Field(min_length=3, max_length=8)
    summary: list[str] = Field(min_length=2, max_length=7)
    sources: list[SourceRef] = Field(min_length=1)
    deeper: str = ""
    examQuestion: str = ""
    glossary: list[GlossaryEntry] = []
    disclaimer: str = ""
    updated: str = ""

    model_config = ConfigDict(extra="forbid", populate_by_name=True)

    @field_validator("goal", "idea", "example")
    @classmethod
    def _not_blank(cls, v: str) -> str:
        if len(v.strip()) < 10:
            raise ValueError("too short")
        return v


# ---------------------------------------------------------------- games
GAMES = (
    "timeline", "lexicon", "navmath", "palace", "nightwatch", "dayshape",
    "spotter", "precis", "fallacy", "treaty", "hydromet", "rapidfire",
)


class GameItem(Strict):
    """One card or round. Fields used depend on the game; level 1-10+."""
    id: str
    level: int = Field(ge=1, le=99)
    prompt: str = ""
    answer: str = ""
    options: list[str] = []
    order: list[str] = []
    data: dict = {}
    lesson: str = ""                      # lesson it came from, if any
    source: str = ""


class GamePack(Strict):
    schema_: int = Field(SCHEMA_VERSION, alias="schema")
    game: Literal[GAMES]                  # type: ignore[valid-type]
    section: ID | Literal["all"] = "all"
    title: str
    maxLevel: int = Field(10, ge=1, le=99)
    items: list[GameItem]
    model_config = ConfigDict(extra="forbid", populate_by_name=True)

    @model_validator(mode="after")
    def _levels(self):
        ids = [i.id for i in self.items]
        if len(ids) != len(set(ids)):
            raise ValueError("duplicate item ids")
        if any(i.level > self.maxLevel for i in self.items):
            raise ValueError("item level above maxLevel")
        return self


# ---------------------------------------------------------------- dictionary
class Dictionary(Strict):
    schema_: int = Field(SCHEMA_VERSION, alias="schema")
    words: list[GlossaryEntry]
    model_config = ConfigDict(extra="forbid", populate_by_name=True)


# ---------------------------------------------------------------- critic
class Claim(Strict):
    text: str
    supported: bool
    source: str = ""
    note: str = ""


class CriticVerdict(Strict):
    passed: bool
    score: int = Field(ge=0, le=100)
    claims: list[Claim] = []
    problems: list[str] = []
    fixes: list[str] = []


# ---------------------------------------------------------------- news
class NewsItem(Strict):
    title: str
    summary: str
    why: str
    terms: list[str] = []
    question: str = ""
    source: str
    link: str
    date: str

    @field_validator("link")
    @classmethod
    def _http(cls, v: str) -> str:
        if not re.match(r"^https?://", v):
            raise ValueError("link must be http(s)")
        return v


# ---------------------------------------------------------------- manifest
class ManifestFile(Strict):
    path: str
    sha256: str = Field(pattern=r"^[0-9a-f]{64}$")
    size: int = Field(ge=0)


class Manifest(Strict):
    schema_: int = Field(SCHEMA_VERSION, alias="schema")
    version: int = Field(ge=1)              # content version, always rises
    minAppVersion: int = 3                  # phone versionCode needed
    created: str
    files: list[ManifestFile]
    changed: list[str] = []                 # paths changed since previous version
    removed: list[str] = []
    model_config = ConfigDict(extra="forbid", populate_by_name=True)

    @model_validator(mode="after")
    def _unique(self):
        paths = [f.path for f in self.files]
        if len(paths) != len(set(paths)):
            raise ValueError("duplicate paths")
        for p in paths:
            if p.startswith(("/", "\\")) or ".." in p.split("/") or "\\" in p:
                raise ValueError(f"unsafe path {p}")
        return self


Subject.model_rebuild()
