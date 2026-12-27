"""Tests for Manzil Studio. Gemini is faked, so no key or internet is needed."""
import json
import os
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
TMP = tempfile.mkdtemp(prefix="studio-test-")
os.environ["MANZIL_STUDIO_HOME"] = TMP
from manzil_studio import core  # noqa: E402

REAL_CONTENT = ROOT.parent / "content"


def make_repo() -> core.Repo:
    d = Path(tempfile.mkdtemp(prefix="studio-repo-"))
    shutil.copytree(REAL_CONTENT, d / "content")
    return core.Repo(str(d))


class LessonTests(unittest.TestCase):
    def test_every_real_lesson_is_valid(self):
        for p in sorted((REAL_CONTENT / "lessons").glob("*.json")):
            with self.subTest(p.name):
                self.assertEqual(core.validate_lesson(json.loads(p.read_text(encoding="utf-8"))), [])

    def test_index_matches_files(self):
        idx = json.loads((REAL_CONTENT / "index.json").read_text(encoding="utf-8"))
        ids = {x["id"] for x in idx["lessons"]}
        for lid in idx["syllabus"]:
            self.assertIn(lid, ids)
            self.assertTrue((REAL_CONTENT / "lessons" / f"{lid}.json").is_file())
        for c in idx["courses"]:
            course = json.loads((REAL_CONTENT / "courses" / f"{c}.json").read_text(encoding="utf-8"))
            plan = course["plan"]
            self.assertEqual(course["id"], c)
            self.assertGreater(course["days"], 0)
            total = sum(plan.values())
            expected = {"c150": (60, 60), "c100": (120, 120), "c365": (20, 30)}[c]
            self.assertTrue(expected[0] <= total <= expected[1], f"{c} day is {total} min")

    def test_bad_lessons_are_caught(self):
        good = json.loads((REAL_CONTENT / "lessons" / "l001.json").read_text(encoding="utf-8"))
        bad = json.loads(json.dumps(good))
        quiz = next(s for s in bad["steps"] if s["type"] == "quiz")
        quiz["questions"][0]["answer"] = 9
        self.assertTrue(any("answer must be" in x for x in core.validate_lesson(bad)))
        bad2 = dict(good, steps=[s for s in good["steps"] if s["type"] != "sources"])
        self.assertTrue(any("sources" in x for x in core.validate_lesson(bad2)))
        self.assertTrue(core.validate_lesson(dict(good, id="lesson1")))
        self.assertTrue(core.validate_lesson({"steps": [{"type": "magic"}]}))

    def test_save_updates_index_and_syllabus(self):
        repo = make_repo()
        lid = repo.next_id()
        d = json.loads((REAL_CONTENT / "lessons" / "l001.json").read_text(encoding="utf-8"))
        d["id"], d["title"] = lid, "Test lesson"
        before = repo.index()["version"]
        repo.save_lesson(d)
        idx = repo.index()
        self.assertEqual(idx["syllabus"][-1], lid)
        self.assertIn(lid, [x["id"] for x in idx["lessons"]])
        self.assertEqual(idx["version"], before + 1)
        self.assertEqual(repo.lesson(lid)["title"], "Test lesson")
        repo.move_in_syllabus(lid, -1)
        self.assertEqual(repo.index()["syllabus"][-2], lid)

    def test_save_refuses_invalid(self):
        repo = make_repo()
        with self.assertRaises(core.LessonError):
            repo.save_lesson({"id": "l999", "title": "x", "subject": "y", "steps": []})

    def test_preview_shows_answers(self):
        d = json.loads((REAL_CONTENT / "lessons" / "l001.json").read_text(encoding="utf-8"))
        text = core.preview_text(d)
        self.assertIn("Lahore Resolution", text)
        self.assertIn("  * ", text)


class GeminiTests(unittest.TestCase):
    def test_draft_and_check_with_fake_gemini(self):
        repo = make_repo()
        calls = []
        sample = json.loads((REAL_CONTENT / "lessons" / "l002.json").read_text(encoding="utf-8"))

        def fake(url, body, headers):
            calls.append((url, body, headers))
            prompt = body["contents"][0]["parts"][0]["text"]
            if "fact checker" in prompt:
                out = {"verdict": "ok", "issues": []}
            else:
                out = dict(sample, id="whatever", review="")
            return {"candidates": [{"content": {"parts": [{"text": "```json\n" + json.dumps(out) + "\n```"}]}}]}

        g = core.Gemini("TEST-KEY-not-real-0000000000", "gemini-helium", transport=fake)
        d = core.draft_lesson(g, repo, "l011", "Allahabad", "Pakistan Affairs", "", [("https://example.org", "Source text")])
        self.assertEqual(d["id"], "l011")
        self.assertIn("Needs owner review", d["review"])
        self.assertEqual(core.validate_lesson(d), [])
        self.assertIn("gemini-helium:generateContent", calls[0][0])
        self.assertEqual(calls[0][2]["x-goog-api-key"], "TEST-KEY-not-real-0000000000")
        self.assertIn("Use ONLY facts found in the SOURCES", calls[0][1]["contents"][0]["parts"][0]["text"])
        self.assertEqual(core.fact_check(g, d, [("u", "t")])["verdict"], "ok")

    def test_draft_needs_sources(self):
        with self.assertRaises(ValueError):
            core.draft_lesson(core.Gemini("k" * 30, transport=lambda *a: {}), make_repo(), "l011", "t", "s", "", [])


class SettingsTests(unittest.TestCase):
    def setUp(self):
        core.Settings.file().unlink(missing_ok=True)

    def test_password_gate(self):
        s = core.Settings.load()
        self.assertTrue(s.password_is_default)
        self.assertTrue(s.check_password("password"))
        self.assertFalse(s.check_password("wrong"))
        with self.assertRaises(ValueError):
            s.set_password("password")
        s.set_password("new-secret-1")
        s2 = core.Settings.load()
        self.assertFalse(s2.password_is_default)
        self.assertFalse(s2.check_password("password"))
        self.assertTrue(s2.check_password("new-secret-1"))
        self.assertNotIn("new-secret-1", core.Settings.file().read_text())

    @unittest.skipUnless(os.name == "nt", "DPAPI is Windows only")
    def test_key_is_encrypted_and_replaceable(self):
        s = core.Settings.load()
        fake = "FAKE-test-key-1234567890-abcd"
        s.set_api_key(fake)
        self.assertNotIn(fake, core.Settings.file().read_text())
        self.assertEqual(core.Settings.load().api_key(), fake)
        self.assertEqual(s.key_hint(), "••••abcd")
        s.set_api_key("SECOND-fake-key-0987654321-wxyz")
        self.assertEqual(core.Settings.load().api_key(), "SECOND-fake-key-0987654321-wxyz")
        with self.assertRaises(ValueError):
            s.set_api_key("short")


if __name__ == "__main__":
    unittest.main()
