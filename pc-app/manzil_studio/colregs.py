"""COLREGs lights, shapes and sound signals as exact data (Rules 21-37, Annex I and IV).

Source: International Regulations for Preventing Collisions at Sea, 1972, as printed in the
USCG Navigation Rules and Regulations Handbook (public domain). The phone draws every
ROR picture from this table, so pictures can never disagree with the rules.

Angles are relative to the bow, clockwise, in degrees. A light is seen by an observer at
relative bearing b (from the vessel to the observer) when b falls inside its arc.
"""
from __future__ import annotations

# Rule 21 arcs: (start, end) clockwise from the bow
ARCS = {
    "masthead": (247.5, 112.5),     # 225 degrees, to 22.5 degrees abaft the beam each side
    "starboard": (0.0, 112.5),      # green, 112.5 degrees
    "port": (247.5, 360.0),         # red, 112.5 degrees
    "stern": (112.5, 247.5),        # white, 135 degrees
    "towing": (112.5, 247.5),       # yellow, 135 degrees, above the sternlight
    "all": (0.0, 360.0),            # all-round, 360 degrees
}
COLOURS = {"white": "#FFFFFF", "red": "#FF3B30", "green": "#34C759", "yellow": "#FFCC00"}

# Rule 22 minimum ranges in nautical miles: by length band
RANGES = {
    "50m+": {"masthead": 6, "side": 3, "stern": 3, "towing": 3, "all": 3},
    "12-50m": {"masthead": 5, "side": 2, "stern": 2, "towing": 2, "all": 2,
               "note": "Masthead 3 miles if under 20 m."},
    "under12m": {"masthead": 2, "side": 1, "stern": 2, "towing": 2, "all": 2},
}


def L(arc: str, colour: str, y: float, x: float = 0.0, flash: bool = False, note: str = "") -> dict:
    """y = height (0 deck .. 1 top), x = fore-aft position (-1 stern .. 1 bow)."""
    d = {"arc": arc, "colour": colour, "y": y, "x": x}
    if flash:
        d["flash"] = True
    if note:
        d["note"] = note
    return d


SIDES = [L("port", "red", 0.35, 0.2), L("starboard", "green", 0.35, 0.2)]
STERN = [L("stern", "white", 0.25, -1.0)]

VESSELS: list[dict] = [
    {"id": "power-under50", "name": "Power-driven vessel under 50 m, underway", "rule": "23(a)",
     "lights": [L("masthead", "white", 0.75, 0.4)] + SIDES + STERN, "shapes": [],
     "sound": "power-way", "category": "power"},
    {"id": "power-over50", "name": "Power-driven vessel 50 m or more, underway", "rule": "23(a)",
     "lights": [L("masthead", "white", 0.65, 0.6), L("masthead", "white", 0.85, -0.3)] + SIDES + STERN, "shapes": [],
     "sound": "power-way", "category": "power"},
    {"id": "power-under12", "name": "Power-driven vessel under 12 m (may show)", "rule": "23(d)(i)",
     "lights": [L("all", "white", 0.7, 0.0)] + SIDES, "shapes": [], "sound": "power-way", "category": "power"},
    {"id": "air-cushion", "name": "Air-cushion vessel in non-displacement mode", "rule": "23(b)",
     "lights": [L("masthead", "white", 0.7, 0.4), L("all", "yellow", 0.9, 0.0, flash=True)] + SIDES + STERN,
     "shapes": [], "sound": "power-way", "category": "power"},
    {"id": "sailing", "name": "Sailing vessel underway", "rule": "25(a)",
     "lights": SIDES + STERN, "shapes": [], "sound": "restricted-group", "category": "sailing"},
    {"id": "sailing-optional", "name": "Sailing vessel with optional red over green", "rule": "25(c)",
     "lights": [L("all", "red", 0.95, 0.3), L("all", "green", 0.85, 0.3)] + SIDES + STERN, "shapes": [],
     "sound": "restricted-group", "category": "sailing"},
    {"id": "sailing-tricolour", "name": "Sailing vessel under 20 m with tricolour lantern", "rule": "25(b)",
     "lights": [L("port", "red", 0.95, 0.0), L("starboard", "green", 0.95, 0.0), L("stern", "white", 0.95, 0.0)],
     "shapes": [], "sound": "restricted-group", "category": "sailing"},
    {"id": "motorsailing", "name": "Sailing vessel also using engine (by day)", "rule": "25(e)",
     "lights": [L("masthead", "white", 0.75, 0.4)] + SIDES + STERN, "shapes": ["cone-down"],
     "sound": "power-way", "category": "power"},
    {"id": "towing-under200", "name": "Power-driven vessel towing, tow 200 m or less", "rule": "24(a)",
     "lights": [L("masthead", "white", 0.6, 0.5), L("masthead", "white", 0.75, 0.5)] + SIDES + STERN
     + [L("towing", "yellow", 0.4, -1.0)], "shapes": [], "sound": "restricted-group", "category": "towing"},
    {"id": "towing-over200", "name": "Power-driven vessel towing, tow over 200 m", "rule": "24(a)",
     "lights": [L("masthead", "white", 0.55, 0.5), L("masthead", "white", 0.7, 0.5), L("masthead", "white", 0.85, 0.5)]
     + SIDES + STERN + [L("towing", "yellow", 0.4, -1.0)], "shapes": ["diamond"], "sound": "restricted-group",
     "category": "towing"},
    {"id": "nuc", "name": "Vessel not under command, making way", "rule": "27(a)",
     "lights": [L("all", "red", 0.9, 0.0), L("all", "red", 0.75, 0.0)] + SIDES + STERN,
     "shapes": ["ball", "ball"], "sound": "restricted-group", "category": "nuc"},
    {"id": "nuc-stopped", "name": "Vessel not under command, not making way", "rule": "27(a)",
     "lights": [L("all", "red", 0.9, 0.0), L("all", "red", 0.75, 0.0)], "shapes": ["ball", "ball"],
     "sound": "restricted-group", "category": "nuc"},
    {"id": "ram", "name": "Vessel restricted in her ability to manoeuvre, making way", "rule": "27(b)",
     "lights": [L("masthead", "white", 0.6, 0.5), L("all", "red", 0.95, 0.0), L("all", "white", 0.85, 0.0),
                L("all", "red", 0.75, 0.0)] + SIDES + STERN, "shapes": ["ball", "diamond", "ball"],
     "sound": "restricted-group", "category": "ram"},
    {"id": "ram-dredging", "name": "Dredging vessel with an obstruction on one side", "rule": "27(d)",
     "lights": [L("all", "red", 0.95, 0.0), L("all", "white", 0.85, 0.0), L("all", "red", 0.75, 0.0),
                L("all", "red", 0.55, 0.0, note="obstructed side"), L("all", "red", 0.45, 0.0, note="obstructed side"),
                L("all", "green", 0.55, 0.0, note="side to pass"), L("all", "green", 0.45, 0.0, note="side to pass")]
     + SIDES + STERN, "shapes": ["ball", "diamond", "ball"], "sound": "restricted-group", "category": "ram",
     "note": "Two balls on the obstructed side, two diamonds on the side to pass."},
    {"id": "mine-clearance", "name": "Vessel engaged in mine clearance", "rule": "27(f)",
     "lights": [L("masthead", "white", 0.6, 0.5), L("all", "green", 0.95, 0.0), L("all", "green", 0.8, 0.0, note="yardarm"),
                L("all", "green", 0.8, 0.0, note="yardarm")] + SIDES + STERN, "shapes": ["ball", "ball", "ball"],
     "sound": "restricted-group", "category": "ram", "note": "Dangerous within 1000 m."},
    {"id": "cbd", "name": "Vessel constrained by her draught", "rule": "28",
     "lights": [L("masthead", "white", 0.6, 0.5), L("all", "red", 0.95, 0.0), L("all", "red", 0.85, 0.0),
                L("all", "red", 0.75, 0.0)] + SIDES + STERN, "shapes": ["cylinder"], "sound": "restricted-group",
     "category": "cbd"},
    {"id": "trawling", "name": "Vessel engaged in trawling, making way", "rule": "26(b)",
     "lights": [L("all", "green", 0.85, 0.2), L("all", "white", 0.7, 0.2), L("masthead", "white", 0.95, -0.4)]
     + SIDES + STERN, "shapes": ["cones-together"], "sound": "restricted-group", "category": "fishing",
     "note": "The masthead light abaft and above the all-round green is optional under 50 m."},
    {"id": "fishing", "name": "Vessel engaged in fishing other than trawling, making way", "rule": "26(c)",
     "lights": [L("all", "red", 0.85, 0.2), L("all", "white", 0.7, 0.2)] + SIDES + STERN,
     "shapes": ["cones-together"], "sound": "restricted-group", "category": "fishing",
     "note": "Gear out more than 150 m: an all-round white light or a cone apex up towards the gear."},
    {"id": "pilot", "name": "Pilot vessel on duty, underway", "rule": "29(a)",
     "lights": [L("all", "white", 0.9, 0.0), L("all", "red", 0.75, 0.0)] + SIDES + STERN, "shapes": [],
     "sound": "power-way", "category": "power"},
    {"id": "anchor-under50", "name": "Vessel at anchor, under 50 m", "rule": "30(a)",
     "lights": [L("all", "white", 0.7, 0.8)], "shapes": ["ball"], "sound": "anchor", "category": "anchor"},
    {"id": "anchor-over50", "name": "Vessel at anchor, 50 m or more", "rule": "30(a)",
     "lights": [L("all", "white", 0.75, 0.9), L("all", "white", 0.45, -0.9)], "shapes": ["ball"],
     "sound": "anchor", "category": "anchor", "note": "At 100 m or more, deck working lights must also be used."},
    {"id": "aground", "name": "Vessel aground", "rule": "30(d)",
     "lights": [L("all", "white", 0.75, 0.9), L("all", "white", 0.45, -0.9), L("all", "red", 0.95, 0.0),
                L("all", "red", 0.8, 0.0)], "shapes": ["ball", "ball", "ball"], "sound": "aground", "category": "anchor"},
]

SHAPES = {
    "ball": "Ball: diameter at least 0.6 m",
    "cone-down": "Cone, apex downwards: base 0.6 m, height equal to diameter",
    "cones-together": "Two cones with apexes together, one above the other",
    "diamond": "Diamond: two cones with bases together",
    "cylinder": "Cylinder: diameter 0.6 m, height twice the diameter",
}

# Rule 32: short blast about 1 s; prolonged blast 4-6 s. "s" short, "P" prolonged, "B" bell, "G" gong.
SIGNALS = [
    {"id": "starboard", "pattern": "s", "meaning": "I am altering my course to starboard", "rule": "34(a)"},
    {"id": "port", "pattern": "ss", "meaning": "I am altering my course to port", "rule": "34(a)"},
    {"id": "astern", "pattern": "sss", "meaning": "I am operating astern propulsion", "rule": "34(a)"},
    {"id": "overtake-stbd", "pattern": "PPs", "meaning": "I intend to overtake you on your starboard side", "rule": "34(c)"},
    {"id": "overtake-port", "pattern": "PPss", "meaning": "I intend to overtake you on your port side", "rule": "34(c)"},
    {"id": "agree", "pattern": "PsPs", "meaning": "Agreement by the vessel about to be overtaken", "rule": "34(c)"},
    {"id": "doubt", "pattern": "sssss", "meaning": "I fail to understand your intentions or doubt your action", "rule": "34(d)"},
    {"id": "bend", "pattern": "P", "meaning": "Nearing a bend where other vessels may be hidden", "rule": "34(e)"},
    {"id": "power-way", "pattern": "P", "meaning": "Restricted visibility: power-driven vessel making way (every 2 min at most)", "rule": "35(a)"},
    {"id": "power-stopped", "pattern": "PP", "meaning": "Restricted visibility: power-driven vessel underway but stopped (every 2 min at most)", "rule": "35(b)"},
    {"id": "restricted-group", "pattern": "Pss", "meaning": "Restricted visibility: NUC, RAM, CBD, sailing, fishing, towing or pushing (every 2 min at most)", "rule": "35(c)"},
    {"id": "towed", "pattern": "Psss", "meaning": "Restricted visibility: manned vessel towed, or last one towed", "rule": "35(e)"},
    {"id": "anchor", "pattern": "B", "meaning": "Restricted visibility: at anchor, bell rung rapidly about 5 s every minute", "rule": "35(g)"},
    {"id": "anchor-warning", "pattern": "sPs", "meaning": "At anchor: warning to an approaching vessel (may be given)", "rule": "35(g)"},
    {"id": "aground", "pattern": "3B3", "meaning": "Restricted visibility: aground, 3 bell strokes, rapid bell, 3 strokes", "rule": "35(h)"},
    {"id": "pilot-id", "pattern": "ssss", "meaning": "Pilot vessel on duty: identity signal added", "rule": "35(k)"},
]

SITUATIONS = [
    {"id": "head-on", "rule": "14", "own": 0, "other": 180, "otherBearing": 0,
     "action": "Both vessels alter course to starboard so each passes on the other's port side."},
    {"id": "crossing", "rule": "15", "own": 0, "other": 270, "otherBearing": 45,
     "action": "The vessel with the other on her own starboard side gives way and avoids crossing ahead."},
    {"id": "overtaking", "rule": "13", "own": 0, "other": 0, "otherBearing": 180,
     "action": "The overtaking vessel keeps out of the way; it is overtaking when coming up from more than 22.5 degrees abaft the beam."},
]

# Rule 18: who keeps out of whose way (each keeps out of the way of those listed)
GIVES_WAY_TO = {
    "power": ["nuc", "ram", "fishing", "sailing"],
    "sailing": ["nuc", "ram", "fishing"],
    "fishing": ["nuc", "ram"],
}


def in_arc(arc: str, rel: float) -> bool:
    """Arc ends count: Rule 21 sidelights show 'from right ahead', so both meet at 0."""
    a, b = ARCS[arc]
    rel %= 360
    if a < b:
        return a <= rel <= b or (rel == 0 and b == 360.0)
    return rel >= a or rel <= b


def visible(vessel: dict, rel: float) -> list[dict]:
    """Lights an observer at relative bearing rel (from the vessel) can see."""
    return [l for l in vessel["lights"] if in_arc(l["arc"], rel)]


def aspect_name(rel: float) -> str:
    rel %= 360
    if rel < 10 or rel > 350:
        return "bow (head-on)"
    if rel < 112.5:
        return "starboard side"
    if rel <= 247.5:
        return "stern"
    return "port side"


def describe(lights: list[dict]) -> str:
    """Words for what is seen, top to bottom, e.g. 'red over red; red, green'."""
    if not lights:
        return "no lights"
    by = sorted(lights, key=lambda l: -l["y"])
    return ", ".join(("flashing " if l.get("flash") else "") + l["colour"] for l in by)


def vessel(vid: str) -> dict:
    return next(v for v in VESSELS if v["id"] == vid)


def table() -> dict:
    return {"arcs": ARCS, "colours": COLOURS, "ranges": RANGES, "vessels": VESSELS, "shapes": SHAPES,
            "signals": SIGNALS, "situations": SITUATIONS, "givesWayTo": GIVES_WAY_TO,
            "source": "COLREGs 1972, USCG Navigation Rules and Regulations Handbook (public domain)",
            "sourceUrl": "https://www.navcen.uscg.gov/sites/default/files/pdf/navRules/navrules.pdf"}
