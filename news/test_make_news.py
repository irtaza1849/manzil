"""Offline tests for make_news.py. Gemini is faked; no internet or key needed."""
import datetime as dt
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import make_news as m  # noqa: E402

NOW = dt.datetime(2026, 12, 27, 6, 0, tzinfo=dt.timezone.utc)
RSS = b"""<?xml version="1.0"?><rss version="2.0"><channel>
<item><title>Senate passes budget bill</title><link>https://example.pk/a</link>
<description>&lt;p&gt;The Senate approved the finance bill on Friday.&lt;/p&gt;</description>
<pubDate>Sat, 27 Dec 2026 02:00:00 +0000</pubDate></item>
<item><title>Old story</title><link>https://example.pk/old</link><description>x</description>
<pubDate>Mon, 01 Dec 2026 02:00:00 +0000</pubDate></item>
<item><title>Climate summit opens</title><link>https://example.com/b</link><description>Leaders meet.</description></item>
</channel></rss>"""


class NewsTests(unittest.TestCase):
    def items(self):
        got = m.parse_feed("Test", RSS, NOW)
        for n, i in enumerate(got):
            i["id"] = f"h{n}"
        return got

    def test_parse_skips_old_and_strips_html(self):
        got = self.items()
        self.assertEqual([i["title"] for i in got], ["Senate passes budget bill", "Climate summit opens"])
        self.assertEqual(got[0]["description"], "The Senate approved the finance bill on Friday.")
        self.assertEqual(got[0]["date"], "27 Dec 2026")

    def test_build_uses_feed_links_and_drops_made_up_ids(self):
        answer = json.dumps({
            "national": [
                {"id": "h0", "title": "Budget approved", "summary": "Pakistan's Senate approved the finance bill.",
                 "why": "Economics and Current Affairs.", "terms": ["Finance bill"], "question": "What is a money bill?",
                 "link": "https://evil.example/fake"},
                {"id": "h99", "title": "Invented", "summary": "Made up."},
            ],
            "international": [{"id": "h1", "title": "Summit", "summary": "World leaders began a climate meeting."}],
        })
        out = m.build(self.items(), answer, "27 December 2026")
        self.assertEqual(len(out["national"]), 1)
        self.assertEqual(out["national"][0]["link"], "https://example.pk/a")  # from the feed, not the AI
        self.assertEqual(out["national"][0]["source"], "Test")
        self.assertEqual(len(out["international"]), 1)

    def test_build_rejects_copied_text(self):
        answer = json.dumps({"national": [{"id": "h0", "title": "T", "summary": "The Senate approved the finance bill on Friday."}]})
        out = m.build(self.items(), answer, "d")
        self.assertEqual(out["national"], [])

    def test_build_limits_to_five(self):
        items = [{"id": f"h{n}", "source": "S", "title": f"t{n}", "description": "", "link": f"https://x/{n}", "date": ""} for n in range(8)]
        answer = json.dumps({"national": [{"id": f"h{n}", "title": "a", "summary": f"s{n}"} for n in range(8)]})
        self.assertEqual(len(m.build(items, answer, "d")["national"]), 5)

    def test_no_key_skips_quietly(self):
        import os
        old = os.environ.pop("GEMINI_API_KEY", None)
        try:
            self.assertEqual(m.main(), 0)
        finally:
            if old is not None:
                os.environ["GEMINI_API_KEY"] = old


if __name__ == "__main__":
    unittest.main()
