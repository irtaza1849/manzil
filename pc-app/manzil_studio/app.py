"""Manzil Studio: the owner's PC app for making and publishing Manzil lessons.

Pipeline (from the plan): collect sources -> draft -> quiz/visuals in the draft -> fact check -> owner approves -> publish.
"""

from __future__ import annotations

import json
import queue
import sys
import threading
import tkinter as tk
import webbrowser
from tkinter import filedialog, messagebox, simpledialog, ttk
from pathlib import Path

if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
    from manzil_studio import core  # type: ignore
else:
    from . import core

APP_NAME = "Manzil Studio"
VERSION = "1.0.0"
GREEN = "#144D36"
OFFWHITE = "#F6F4EE"


class Studio(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title(f"{APP_NAME} {VERSION}")
        self.geometry("1180x780")
        self.minsize(900, 600)
        self.configure(bg=OFFWHITE)
        self.settings = core.Settings.load()
        self.jobs: queue.Queue = queue.Queue()
        self.sources: list[tuple[str, str]] = []
        self._icon()
        self._style()

        top = tk.Frame(self, bg=GREEN)
        top.pack(fill="x")
        tk.Label(top, text="Manzil Studio", fg="white", bg=GREEN, font=("Georgia", 18, "bold"), padx=16, pady=10).pack(side="left")
        tk.Label(top, text="Make lessons from sources, check them, publish to the app", fg="#cfe6da", bg=GREEN, font=("Segoe UI", 10)).pack(side="left")

        self.status = tk.StringVar(value="Ready.")
        ttk.Label(self, textvariable=self.status, anchor="w").pack(side="bottom", fill="x", padx=12, pady=(0, 8))
        self.nb = ttk.Notebook(self)
        self.nb.pack(fill="both", expand=True, padx=10, pady=10)
        self.nb.enable_traversal()  # Ctrl+Tab moves between tabs
        self._new_lesson_tab()
        self._lessons_tab()
        self._settings_tab()

        self.after(150, self._poll)

    # ------------------------------------------------------------ look
    def _icon(self) -> None:
        for p in (Path(getattr(sys, "_MEIPASS", "")) / "manzil.png", Path(__file__).resolve().parent / "manzil.png"):
            if p.is_file():
                try:
                    self._img = tk.PhotoImage(file=str(p)).subsample(8, 8)
                    self.iconphoto(True, self._img)
                except tk.TclError:
                    pass
                return

    def _style(self) -> None:
        s = ttk.Style(self)
        try:
            s.theme_use("vista")
        except tk.TclError:
            pass
        s.configure("TNotebook.Tab", padding=(14, 6), font=("Segoe UI", 10))
        s.configure("Accent.TButton", font=("Segoe UI", 10, "bold"))
        s.configure("H.TLabel", font=("Segoe UI", 11, "bold"))

    # ------------------------------------------------------------ background work
    def work(self, label: str, fn, done) -> None:
        """Runs fn in a thread so the window never freezes; done(result) runs on the UI thread."""
        self.status.set(label + "…")
        self.config(cursor="watch")

        def target():
            try:
                self.jobs.put((done, fn(), None))
            except Exception as e:  # shown to the owner
                self.jobs.put((done, None, e))

        threading.Thread(target=target, daemon=True).start()

    def _poll(self) -> None:
        try:
            while True:
                done, result, err = self.jobs.get_nowait()
                self.config(cursor="")
                if err:
                    self.status.set("Problem: " + str(err).splitlines()[0][:150])
                    messagebox.showerror(APP_NAME, str(err))
                else:
                    self.status.set("Done.")
                    done(result)
        except queue.Empty:
            pass
        self.after(150, self._poll)

    def repo(self) -> core.Repo:
        return core.Repo(self.settings.repo_path)

    # ------------------------------------------------------------ new lesson
    def _new_lesson_tab(self) -> None:
        f = ttk.Frame(self.nb, padding=10)
        self.nb.add(f, text="  New lesson  ")
        left = ttk.Frame(f)
        left.pack(side="left", fill="y", padx=(0, 10))

        ttk.Label(left, text="1. What is the lesson about?", style="H.TLabel").pack(anchor="w")
        self.topic = tk.StringVar()
        self.subject = tk.StringVar(value="Pakistan Affairs")
        ttk.Label(left, text="Topic (one idea)").pack(anchor="w", pady=(6, 0))
        ttk.Entry(left, textvariable=self.topic, width=44).pack(anchor="w")
        ttk.Label(left, text="Subject (CSS paper)").pack(anchor="w", pady=(6, 0))
        ttk.Combobox(left, textvariable=self.subject, width=41, values=[
            "Pakistan Affairs", "Current Affairs", "Islamic Studies", "English Essay", "English Precis and Composition",
            "General Science and Ability", "Everyday Science", "International Relations", "Economics", "Geography", "History",
        ]).pack(anchor="w")
        ttk.Label(left, text="Notes for the writer (optional)").pack(anchor="w", pady=(6, 0))
        self.notes = tk.Text(left, width=44, height=3, wrap="word", font=("Segoe UI", 10))
        self.notes.pack(anchor="w")

        ttk.Label(left, text="2. Sources (one link per line)", style="H.TLabel").pack(anchor="w", pady=(12, 0))
        ttk.Label(left, text="Use trusted pages: official, encyclopaedia, textbooks.", foreground="#555").pack(anchor="w")
        self.urls = tk.Text(left, width=44, height=6, wrap="none", font=("Consolas", 9))
        self.urls.pack(anchor="w")
        ttk.Button(left, text="Fetch sources", command=self.fetch_sources).pack(anchor="w", pady=4)
        self.src_info = tk.StringVar(value="No sources fetched yet.")
        ttk.Label(left, textvariable=self.src_info, wraplength=330, foreground="#555").pack(anchor="w")

        ttk.Label(left, text="3. Draft and check", style="H.TLabel").pack(anchor="w", pady=(12, 0))
        ttk.Button(left, text="Draft lesson with AI", style="Accent.TButton", command=self.draft).pack(anchor="w", pady=2)
        ttk.Button(left, text="Fact-check the draft with AI", command=self.check).pack(anchor="w", pady=2)
        ttk.Button(left, text="New empty lesson (write it yourself)", command=self.blank).pack(anchor="w", pady=2)
        row = ttk.Frame(left)
        row.pack(anchor="w", pady=2)
        ttk.Button(row, text="Check format", command=self.validate).pack(side="left")
        ttk.Button(row, text="Show preview", command=self.show_preview).pack(side="left", padx=4)

        ttk.Label(left, text="4. Approve", style="H.TLabel").pack(anchor="w", pady=(12, 0))
        self.push = tk.BooleanVar(value=True)
        ttk.Checkbutton(left, text="Upload to GitHub (phones download it on Wi-Fi)", variable=self.push).pack(anchor="w")
        ttk.Button(left, text="Approve and publish", style="Accent.TButton", command=self.publish).pack(anchor="w", pady=4)

        right = ttk.Notebook(f)
        right.pack(side="left", fill="both", expand=True)
        self.editor = self._text_tab(right, "Lesson (JSON, editable)", font=("Consolas", 10))
        self.preview = self._text_tab(right, "Preview", font=("Segoe UI", 10))
        self.report = self._text_tab(right, "Fact-check report", font=("Segoe UI", 10))
        self.right = right

    def _text_tab(self, nb: ttk.Notebook, title: str, font) -> tk.Text:
        fr = ttk.Frame(nb)
        nb.add(fr, text=title)
        t = tk.Text(fr, wrap="word", font=font, undo=True, padx=8, pady=8)
        sb = ttk.Scrollbar(fr, command=t.yview)
        t.configure(yscrollcommand=sb.set)
        sb.pack(side="right", fill="y")
        t.pack(fill="both", expand=True)
        return t

    def lesson_json(self) -> dict:
        text = self.editor.get("1.0", "end").strip()
        if not text:
            raise ValueError("The lesson editor is empty.")
        try:
            return json.loads(text)
        except json.JSONDecodeError as e:
            raise ValueError(f"The JSON has a mistake at line {e.lineno}, column {e.colno}: {e.msg}")

    def set_editor(self, d: dict) -> None:
        self.editor.delete("1.0", "end")
        self.editor.insert("1.0", json.dumps(d, ensure_ascii=False, indent=2))
        self.show_preview()

    def fetch_sources(self) -> None:
        urls = [u.strip() for u in self.urls.get("1.0", "end").splitlines() if u.strip().startswith("http")]
        if not urls:
            messagebox.showinfo(APP_NAME, "Add at least one link that starts with http.")
            return

        def fn():
            got, failed = [], []
            for u in urls:
                try:
                    got.append((u, core.fetch_source(u)))
                except Exception as e:
                    failed.append(f"{u}: {e}")
            return got, failed

        def done(r):
            self.sources, failed = r
            info = f"{len(self.sources)} source(s) ready, {sum(len(t) for _, t in self.sources):,} characters."
            if failed:
                info += "\nCould not fetch:\n" + "\n".join(failed)
            self.src_info.set(info)

        self.work("Fetching sources", fn, done)

    def gemini(self) -> core.Gemini:
        if not self.settings.has_key:
            raise RuntimeError("Add your Gemini API key in Settings first.")
        return core.Gemini(self.settings.api_key(), self.settings.model)

    def draft(self) -> None:
        if not self.topic.get().strip():
            messagebox.showinfo(APP_NAME, "Write the topic first.")
            return
        if not self.sources:
            messagebox.showinfo(APP_NAME, "Fetch the sources first. Lessons are written only from sources.")
            return
        try:
            g, repo = self.gemini(), self.repo()
        except Exception as e:
            messagebox.showerror(APP_NAME, str(e))
            return
        lid = repo.next_id()
        fn = lambda: core.draft_lesson(g, repo, lid, self.topic.get().strip(), self.subject.get().strip(), self.notes.get("1.0", "end").strip(), self.sources)

        def done(d):
            self.set_editor(d)
            problems = core.validate_lesson(d)
            self.right.select(1)
            if problems:
                messagebox.showwarning(APP_NAME, "Draft ready, but fix these before publishing:\n\n" + "\n".join(problems[:15]))

        self.work("Drafting the lesson (this can take a minute)", fn, done)

    def check(self) -> None:
        try:
            d, g = self.lesson_json(), self.gemini()
        except Exception as e:
            messagebox.showerror(APP_NAME, str(e))
            return
        if not self.sources:
            messagebox.showinfo(APP_NAME, "Fetch the sources first, so the check can compare against them.")
            return

        def done(r):
            lines = [f"Verdict: {r.get('verdict', '?')}", ""]
            for i in r.get("issues", []) or []:
                lines += [f"Where: {i.get('where', '')}", f"Claim: {i.get('claim', '')}", f"Problem: {i.get('problem', '')}", f"Fix: {i.get('fix', '')}", ""]
            if not r.get("issues"):
                lines.append("No problems found. Still read it yourself before approving.")
            self.report.delete("1.0", "end")
            self.report.insert("1.0", "\n".join(lines))
            self.right.select(2)

        self.work("Fact-checking", lambda: core.fact_check(g, d, self.sources), done)

    def blank(self) -> None:
        try:
            lid = self.repo().next_id()
        except Exception as e:
            messagebox.showerror(APP_NAME, str(e))
            return
        self.set_editor({
            "id": lid, "title": self.topic.get() or "New lesson", "subject": self.subject.get(), "minutes": 7,
            "review": "Needs owner review.", "glossary": [],
            "steps": [
                {"type": "goal", "title": "Today's goal", "body": ""},
                {"type": "recall", "title": "Quick recall", "prompt": "", "answer": ""},
                {"type": "idea", "title": "One big idea", "body": ""},
                {"type": "example", "title": "A Pakistani example", "body": ""},
                {"type": "quiz", "title": "Quick quiz", "questions": [{"q": "", "options": ["", "", "", ""], "answer": 0, "explain": ""}]},
                {"type": "summary", "title": "Summary", "points": [""]},
                {"type": "deeper", "title": "Go deeper", "body": "", "cssQuestion": ""},
                {"type": "sources", "title": "Sources", "items": [{"title": "", "url": "", "note": ""}]},
            ],
        })
        self.right.select(0)

    def validate(self) -> bool:
        try:
            d = self.lesson_json()
        except ValueError as e:
            messagebox.showerror(APP_NAME, str(e))
            return False
        p = core.validate_lesson(d)
        if p:
            messagebox.showwarning(APP_NAME, "Please fix:\n\n" + "\n".join(p[:25]))
            return False
        self.status.set("Format OK.")
        return True

    def show_preview(self) -> None:
        try:
            d = self.lesson_json()
        except ValueError as e:
            self.status.set(str(e))
            return
        self.preview.delete("1.0", "end")
        self.preview.insert("1.0", core.preview_text(d))

    def publish(self) -> None:
        if not self.validate():
            return
        d = self.lesson_json()
        if not messagebox.askyesno(APP_NAME, f"Publish \"{d['title']}\" ({d['id']})?\n\nYou have read it and checked the facts against the sources."):
            return
        repo = self.repo()

        def fn():
            repo.save_lesson(d)
            return core.publish(str(repo.root), f"Add lesson {d['id']}: {d['title']}", push=self.push.get())

        def done(out):
            self.refresh_lessons()
            messagebox.showinfo(APP_NAME, "Published." + (" Phones will download it on Wi-Fi." if self.push.get() else " Saved on this PC only."))

        self.work("Publishing", fn, done)

    # ------------------------------------------------------------ lessons list
    def _lessons_tab(self) -> None:
        f = ttk.Frame(self.nb, padding=10)
        self.nb.add(f, text="  Lessons  ")
        ttk.Label(f, text="Syllabus order: courses take lessons from the top. 150-day: 5 a day; 100-day: 10 a day; 365-day: 2 a day.").pack(anchor="w")
        cols = ("pos", "id", "title", "subject", "minutes")
        self.tree = ttk.Treeview(f, columns=cols, show="headings", height=20)
        for c, w in zip(cols, (50, 70, 420, 260, 70)):
            self.tree.heading(c, text=c.title())
            self.tree.column(c, width=w, anchor="w")
        self.tree.pack(fill="both", expand=True, pady=6)
        bar = ttk.Frame(f)
        bar.pack(anchor="w")
        ttk.Button(bar, text="Open in editor", command=self.open_lesson).pack(side="left", padx=2)
        ttk.Button(bar, text="Move up", command=lambda: self.move(-1)).pack(side="left", padx=2)
        ttk.Button(bar, text="Move down", command=lambda: self.move(1)).pack(side="left", padx=2)
        ttk.Button(bar, text="Upload order changes", command=self.push_order).pack(side="left", padx=2)
        ttk.Button(bar, text="Refresh", command=self.refresh_lessons).pack(side="left", padx=2)
        ttk.Button(bar, text="Run today's news job now", command=self.news_now).pack(side="left", padx=(20, 2))
        self.refresh_lessons()

    def refresh_lessons(self) -> None:
        self.tree.delete(*self.tree.get_children())
        try:
            idx = self.repo().index()
        except Exception as e:
            self.status.set(str(e))
            return
        info = {x["id"]: x for x in idx["lessons"]}
        order = idx["syllabus"] + [x for x in info if x not in idx["syllabus"]]
        for n, lid in enumerate(order):
            x = info.get(lid, {"title": "(missing file)", "subject": "", "minutes": ""})
            self.tree.insert("", "end", iid=lid, values=(n + 1 if lid in idx["syllabus"] else "-", lid, x["title"], x["subject"], x["minutes"]))

    def selected(self) -> str | None:
        s = self.tree.selection()
        return s[0] if s else None

    def open_lesson(self) -> None:
        lid = self.selected()
        if lid:
            self.set_editor(self.repo().lesson(lid))
            self.nb.select(0)
            self.right.select(0)

    def move(self, delta: int) -> None:
        lid = self.selected()
        if lid:
            self.repo().move_in_syllabus(lid, delta)
            self.refresh_lessons()
            self.tree.selection_set(lid)

    def push_order(self) -> None:
        self.work("Uploading", lambda: core.publish(self.settings.repo_path, "Change lesson order"), lambda _: messagebox.showinfo(APP_NAME, "Order uploaded."))

    def news_now(self) -> None:
        self.work("Starting the news job", core.run_news_job, lambda m: messagebox.showinfo(APP_NAME, m))

    # ------------------------------------------------------------ settings
    def _settings_tab(self) -> None:
        f = ttk.Frame(self.nb, padding=16)
        self.nb.add(f, text="  Settings  ")
        ttk.Label(f, text="Manzil folder (the copy of the GitHub repository)", style="H.TLabel").pack(anchor="w")
        row = ttk.Frame(f)
        row.pack(anchor="w", fill="x")
        self.repo_var = tk.StringVar(value=self.settings.repo_path)
        ttk.Entry(row, textvariable=self.repo_var, width=70).pack(side="left")
        ttk.Button(row, text="Choose…", command=self.choose_repo).pack(side="left", padx=4)

        ttk.Label(f, text="Gemini", style="H.TLabel").pack(anchor="w", pady=(18, 0))
        self.key_info = tk.StringVar()
        ttk.Label(f, textvariable=self.key_info).pack(anchor="w")
        ttk.Button(f, text="Add / change API key", style="Accent.TButton", command=self.change_key).pack(anchor="w", pady=4)
        ttk.Label(f, text="The key is encrypted with Windows (only your account on this PC can read it). "
                          "It can also update the GitHub secret used by the daily news job.", wraplength=700, foreground="#555").pack(anchor="w")
        lnk = ttk.Label(f, text="Get a free key: aistudio.google.com/apikey", foreground="#1a5fb4", cursor="hand2")
        lnk.pack(anchor="w", pady=(4, 0))
        lnk.bind("<Button-1>", lambda _: webbrowser.open("https://aistudio.google.com/apikey"))
        ttk.Label(f, text="Model name").pack(anchor="w", pady=(10, 0))
        self.model_var = tk.StringVar(value=self.settings.model)
        ttk.Entry(f, textvariable=self.model_var, width=30).pack(anchor="w")
        ttk.Button(f, text="Save settings", command=self.save_settings).pack(anchor="w", pady=10)
        ttk.Label(f, text="Free-tier Gemini content may be used and reviewed by Google. Do not send private information.",
                  foreground="#8a4b00").pack(anchor="w", pady=(10, 0))
        ttk.Label(f, text=f"{APP_NAME} {VERSION} · not affiliated with FPSC.", foreground="#555").pack(anchor="w", pady=(20, 0))
        self._refresh_key()

    def _refresh_key(self) -> None:
        try:
            hint = self.settings.key_hint()
        except OSError:
            hint = "Saved key cannot be read on this account; add it again"
        self.key_info.set(f"API key: {hint}   ·   Model: {self.settings.model}")

    def choose_repo(self) -> None:
        d = filedialog.askdirectory(initialdir=self.repo_var.get() or "D:\\")
        if d:
            self.repo_var.set(d)

    def save_settings(self) -> None:
        self.settings.repo_path = self.repo_var.get().strip()
        self.settings.model = self.model_var.get().strip() or core.DEFAULT_MODEL
        self.settings.save()
        self._refresh_key()
        self.refresh_lessons()
        self.status.set("Settings saved.")

    def change_key(self) -> None:
        """Owner's design: password first (starts as "password"), then the key; it is then used everywhere."""
        s = self.settings
        pw = simpledialog.askstring(APP_NAME, "Settings password" + (" (the first time it is: password)" if s.password_is_default else ""), show="•", parent=self)
        if pw is None:
            return
        if not s.check_password(pw):
            messagebox.showerror(APP_NAME, "Wrong password.")
            return
        if s.password_is_default:
            while True:
                n1 = simpledialog.askstring(APP_NAME, "\"password\" is in the public code, so choose your own now (6+ characters):", show="•", parent=self)
                if n1 is None:
                    return
                n2 = simpledialog.askstring(APP_NAME, "Type the new password again:", show="•", parent=self)
                if n1 != n2:
                    messagebox.showerror(APP_NAME, "The two passwords are different.")
                    continue
                try:
                    s.set_password(n1)
                    break
                except ValueError as e:
                    messagebox.showerror(APP_NAME, str(e))
        key = simpledialog.askstring(APP_NAME, "Paste your Gemini API key:", show="•", parent=self)
        if not key:
            return
        try:
            s.set_api_key(key)
        except ValueError as e:
            messagebox.showerror(APP_NAME, str(e))
            return
        self._refresh_key()
        if messagebox.askyesno(APP_NAME, "Key saved on this PC.\n\nAlso update it on GitHub, for the daily news job?"):
            self.work("Updating the GitHub secret", lambda: core.set_github_secret(key), lambda m: messagebox.showinfo(APP_NAME, "GitHub secret updated."))


def main() -> None:
    Studio().mainloop()


if __name__ == "__main__":
    main()
