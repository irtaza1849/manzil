# Manzil Studio (Windows): build spec (from the owner, 31 December 2026)

Role: Principal Systems & Data-Pipeline Engineer. Build Manzil Studio, a Windows background content factory (Python 3.12+, FastAPI local daemon with a lightweight tray and web control panel) that starts with Windows, builds all study material for Manzil, verifies accuracy with a second-pass critic, respects free-tier Gemini quotas and publishes atomic data bundles to the public GitHub repository.

Core principle: subjects, courses, levels, books, visuals and games are data (JSON + media + SHA-256 manifests), not app code.
Security: Gemini keys never in source code or the public repo. Local key in Windows Credential Manager / DPAPI; GitHub Actions (daily news) uses an encrypted repository secret.

Owner's choice (31 Dec 2026): fully automatic publishing, no review marks shown to users. The silent critic gate stays: ungrounded lessons are rewritten or quarantined, never published.

Owner's key rule (31 Dec 2026): key entry must be very easy and never part of any build. Studio: paste once ("Add key"), saved to Windows Credential Manager and pushed to the GitHub secret automatically. Phone: "Get key from PC" scans a QR code that Studio shows on request; no typing. Changing the key = paste in Studio, rescan on phones.

1. Background daemon and resumable queue
- Windows startup integration; tray status: Idle, Generating, Verifying, Rate-Limited, Publishing, Paused, Error.
- Persistent SQLite job queue: syllabus_plan, source_fetch, draft_lesson, critic_verify, media_build, pack_release.
- Quota-aware token bucket (RPM/RPD caps), exponential backoff with jitter on 429/503, checkpointing so a reboot resumes at the unfinished item.

2. Syllabus and sources
- Planner: every CSS subject/optional and all 11 Navy subjects into ordered Basic, Intermediate, Advanced modules and 5-8 minute lessons.
- Allowlisted, auditable sources: USCG/IMO COLREGs, Bowditch, public US Navy manuals, UN and ICRC maritime law texts, NOAA, public/official history and Indian Orbit sources.
- Wikimedia Commons fetcher: licence check, attribution, author/title metadata, thumbnail and full-size staging.
- Manual: ingest PDF, DOCX, TXT and URLs; create/edit/reorder/pause/delete subjects, courses, levels, lessons; re-run critic; push model and secret to GitHub Actions for news (up to 5 Pakistan + 5 World).

3. Generation, visuals, critic
- Schema-validated lessons with all 9 steps, Go Deeper and Urdu glossary.
- 2+ visuals per lesson where helpful (diagrams, tables/charts, COLREGs aspect specs, ship galleries).
- Critic: grounding against source chunks, fake citations, invented past papers, schema validity. Fail: rewrite up to N times, then quarantine; never publish wrong facts.

4. Deterministic pack compilers for all 12 games, levels 1-10
ROR light/shape/sound tables (exact arcs, day shapes, whistle sequences); Indian Orbit recognition and sensor decks; CSS precis/argument/timeline/lexicon/treaty banks; maths and nav-math generators with verified answers.

5. Atomic GitHub publisher
manifest.json with semantic version, min_app_version, per-file SHA-256 and sizes, section/course diffs; publish only changed files.

Output: Pydantic v2 schemas (Manifest, Lesson, VisualSpec, GamePack, CriticVerdict, NewsItem); SQLite queue and quota-aware Gemini client with DPAPI/keyring; PDF/DOCX/URL and Wikimedia ingestors; generator, critic and quarantine; pack compilers; GitHub publisher and news workflow; CLI, tray/daemon entry point; pytest for resume-after-crash, critic quarantine and delta manifests.
