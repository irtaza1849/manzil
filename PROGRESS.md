# Manzil: progress

New session: read this file and Manzil-plan.md first. Update this file after every piece of work.

## Now (31 December 2026): version 3.0.0 built and tested
The owner gave two full build specs (saved in docs/specs/android-app-spec.md and docs/specs/studio-spec.md) and these decisions:
- Navy is a separate section with 11 subjects; ROR most important, Indian Orbit second. Multiple Navy courses.
- Manzil Studio is fully automatic, starts with Windows, runs in the background; manual add/edit of books, files, links, subjects and courses stays as an option, with no code changes needed.
- Choice C: lessons publish automatically with no review marks. A silent fact-check gate stays: failing lessons are rewritten, then held back on the PC ("Held back" tab), never published.
- Key entry must be easy and never in any build: paste once in Studio (Windows Credential Manager, pushed to the GitHub secret automatically); phone gets it by scanning the QR code Studio shows ("Show code for my phone"). The QR path needs no password; typing a key by hand stays behind the password.

Done:
- Manzil Studio 2.0 (pc-app/manzil_studio, commit 3a83bdb): Python 3.13 (D:\Irtaza\softwares\Python313, venv D:\Irtaza\softwares\studio313). FastAPI panel on 127.0.0.1:47615 with token, tray icon, start with Windows, SQLite job queue (resumes after crash), quota-aware Gemini client, ingestion (PDF, Word, text, links, Wikipedia), Wikimedia photos via the en.wikipedia API (commons.wikimedia.org does not resolve on this PC), planner, writer, critic gate, quarantine, 12 game pack compilers, COLREGs rule table, delta manifest publisher. Installer: pc-app/installer-output/ManzilStudio-Setup-2.0.0.exe (build with pc-app/build.ps1).
- Content format v3 in content/v3 (catalog.json, lessons, packs, colregs.json, dictionary.json, manifest.json, now version 3). 1.0 files (content/index.json, content/lessons) are kept unchanged for 1.0 phones.
- Android 3.0.0 (versionCode 3, minSdk 26): CSS/Navy switch on Home, subjects by level, courses of four kinds (fixed, ladder, cycle, revision) from the catalog, 9-step lessons (recall before reveal, picture carousel with zoom, 5 activity types: order, match, label, gap, fix), Urdu dictionary bottom sheet (Nastaliq, roman, meaning, context), exact resume (step, question, scroll), Bridge night mode (turn a ship, lights and arcs from the rule table, day shapes, sound signals), photo gallery per subject, 12 games with levels (80% to move up), revision with ease (fast correct answers skip a box), My mistakes log, notes export (Markdown and JSON), topic/weekly tests and 30-minute timed mocks with time per question and weak topics, sepia and high-contrast themes, "Get key from PC" QR reader (ZXing core). Content updates: atomic SHA-256 checked sync with rollback (ContentStore). Database v3 (auto-migration from v2).
- release/Manzil-3.0.0.apk. Published on GitHub release v3.0.0 with ManzilStudio-Setup-2.0.0.exe (https://github.com/irtaza1849/manzil/releases/tag/v3.0.0); both also copied to the Desktop.

Tested by Claude (31 December 2026):
- Android unit tests: 29 pass (spaced intervals and ease, planner for all course kinds, content sync: damaged file, bad catalog, newer-app content, rollback to previous and to bundled content, keeps 2 versions, path escape, QR payload parsing).
- Emulator (Android 16): 1.0.0 with progress (1 lesson done, 1 lesson at step 3, 9 revision questions) upgraded to 3.0.0 over the top: all kept; lesson reopened at step 3. Picture step, order activity and Check, quiz wrong answer -> My mistakes. Navy section and its courses. Bridge night mode head-on and starboard views (green on the left when head-on: correct). Night-Watch game played to the result screen. Revision answer moves the box. Sepia theme. QR key: a FAKE key QR made by Studio's own code, read from a picture, saved with no password (shown as ••••qqqq). No crashes in the log.
- Studio: 18 tests pass, 1 skipped (UNCLOS text not downloaded). Built exe started with no console, panel and status answered, requests without the token refused. Found and fixed: with no console the panel never started (uvicorn logging); output now goes to studio.log.
- Real content sync from GitHub on the emulator: a test build with older bundled content moved to content version 4, downloading changed files with hash checks; lessons and progress fine afterwards.
- Found and fixed before release: Studio wrote content JSON with Windows line endings while Git stores LF, so every phone hash check would have failed (now LF, .gitattributes keeps Git from converting, test added). "Check now (any internet)" did not really ignore Wi-Fi only (fixed; it also replaces a waiting check). Settings now shows the content version and the last sync note.
- Fixed after testing: Night-Watch question asked "which side" but answers named only the vessel (now "What is it?", the side is explained after); short category names in Bridge mode.
Not tested: the real Gemini path anywhere (no key on this PC; Claude must not use the owner's key), the tray icon menu by hand, a phone camera photo of a real screen QR, Android 11 with 3.0, a real phone with 3.0, the Studio installer install/uninstall for 2.0.
Not done from the spec: biometric lock and DataStore (settings stay in SharedPreferences; key in Android Keystore).
Studio 2.0.1 (31 December 2026): the owner's install on another PC crashed ("Access is denied: 'content'") because Studio expected this PC's project folder and Git. Fixed: on any PC without the Git project folder Studio keeps its own workspace in %APPDATA%\ManzilStudio\workspace, first copies the published content from GitHub (hash-checked; bundled starter content if offline), and uploads with a GitHub fine-grained token over HTTPS (no Git or GitHub CLI needed; token in Credential Manager; also sets the news secret/variable and starts the news job). Files waiting to upload are remembered across failures. Start-up errors show a plain message and go to studio.log. Tested: 24 Studio tests (fresh PC offline, download, token upload with a fake GitHub, secret encryption); real installer installed silently, started from C:\Windows\System32 with no project folder: downloaded content v4 from GitHub and ran; uninstall clean. Not tested: a real upload with a real GitHub token (needs the owner's token).
Studio 2.0.2 (1 January 2027): up to 6 Gemini keys (Key and settings → Gemini keys). Limits count per key; when a key is used up or rejected, new tasks go to the next free key, and a task a key already started waits for that same key. Key 1 is the one sent to GitHub and to the phone. The panel is sent with no-cache so updates show at once. Tested: 27 Studio tests (key order, switching, half-done task waits for its key); panel add, duplicate refusal and remove with fake keys; "Show code for my phone" shows and hides the QR; the phone (emulator, app 3.0.0) read a photo-like copy of that QR and saved the fake key and model. Not tested: a real phone camera, real Gemini quota running out.
Release v3.0.1 (1 January 2027): app 3.0.1 + Studio 2.0.3.
- Studio 2.0.3: with 2+ Gemini keys, key 1 is kept for the phone only (QR gives it); Studio works with the others; the GitHub news job uses key 2. New end-to-end test drives every panel function (keys, settings, pause, subjects, courses, catalog, upload, links, sources, lesson edit/recheck/rewrite/move/delete, held, retry, publish, news, GitHub) on both the owner PC and a fresh PC. 31 Studio tests pass.
- App 3.0.1: Settings → "Share key with another phone (needs password)" shows the key QR on the phone (hides after 2 minutes); another phone scans it with "Get key from PC". Tested on the emulator: upgrade from 3.0.0 keeps the key; password gate (wrong password refused, first-time new password); the shown code was read back by the app's scanner and saved; no crashes. 30 app unit tests pass. Not tested: a real second phone's camera.
Studio 2.0.4 (1 January 2027): "Sign in with GitHub" (device code) using the owner's GitHub App "Manzil Studio" (Client ID Iv23liUpqlJaOrYK6vtR, public; installed only on manzil; Actions, Contents, Secrets, Variables read and write; device flow on). Login kept in Credential Manager, renews itself (8-hour token, 6-month refresh token, no client secret needed). Token paste stays under "Advanced". Tested: 33 Studio tests (fake GitHub: pending, slow down, done, renewal, refused, expired); real GitHub gave a sign-in code to the panel. Not tested: pressing Authorize on GitHub (needs the owner) and a real upload through the sign-in.
Studio 2.0.5 (1 January 2027): Gemini keys sync between PCs (owner's decision, "regardless its exposed"). The key list is kept in the repository Actions variable MANZIL_STUDIO_KEYS (not public; readable by anyone with access to the repo's settings/API), never in repo files (Google would disable keys found there). Sync: after add/remove (push), on sign-in and every 10 minutes (pull), "Sync now" button; a PC's first sync merges its keys with the list. Tested: 34 Studio tests incl. a two-PC sync test with a fake GitHub. Not tested: two real PCs.
Studio 2.0.6 (1 January 2027): fixed a bug found in a real upload from another PC. New-PC workspaces had no content/vocab.json, so content version 6 shipped a word game with 39 words instead of 69. Now the workspace downloads vocab.json (bundled copy if offline), and building packs stops instead of publishing without it. Content version 7, published from this PC, restored the word game (74 words). Tested: 34 Studio tests; the built exe on a fresh home downloaded vocab.json and v3.
**Next for the owner:** 1) install ManzilStudio-Setup-2.0.6.exe on every PC, open "Key and settings", paste the Gemini key once, and on any PC other than this one also "Connect GitHub" (steps are on that page); 2) on the phone install Manzil-3.0.0.apk over the old app, then Settings -> "Get key from PC (scan QR)"; 3) leave the PC on: Studio writes lessons by itself, starting with ROR.

## Before (27 December 2026)
Version 1.0.0 is built, tested on emulators and published (27 December 2026).
- Phone app: release/Manzil-1.0.0.apk, also on GitHub release v1.0.0. Installs over 0.1.0 and keeps progress.
- PC app "Manzil Studio": pc-app/ (source), pc-app/installer/ManzilStudio-Setup-1.0.0.exe, also on the release.
- Daily news job: .github/workflows/news.yml (06:30 Pakistan time). It skips quietly until the owner adds the GEMINI_API_KEY secret.
**Next for the owner:** 1) add the Gemini key (phone Settings, PC app Settings, which can also set the GitHub secret); 2) check lessons l001-l010 (all marked "Needs owner review"); 3) make more lessons with Manzil Studio. Only 10 lessons exist: the 150-day course has lessons for days 1-2, the 100-day for day 1, the 365-day for days 1-5. Later days say "not written yet".

## Version 1.0.0 (27 December 2026)
Built:
- Three courses, run side by side: 150 days x 1 h (5 lessons: 35 min lessons, 10 revision, 10 games, 5 news), 100 days x 2 h (10 lessons: 70/20/20/10), 365 days x 25 min (2 lessons: 15/5/3/2). Writing replaces games and news every 7th day (every 4th in the 100-day course). Content files: content/courses, content/index.json (syllabus order), content/lessons, content/vocab.json.
- Day screen, course road per course, lesson player with tap-a-word Urdu meaning (Noto Nastaliq Urdu font, OFL), "Go deeper" step with an exam-style question, notes (key points, highlights, my mistakes filled in by itself).
- Revision of missed questions after 1, 3, 7, 16, 35 days. Practice test (15 mixed questions, exam mode, score, accuracy, time, weak subjects, history).
- Games, levels 1-10: timeline, word builder (Urdu hint), mental maths (60 s), memory palace.
- News screen (reads news/latest.json from GitHub). Lessons and news download by themselves (Wi-Fi only by default) and are checked before saving.
- Writing check: photo or gallery, blur check, EXIF rotation and manual rotate, a queue that survives no internet, Gemini typing exactly as written, owner fixes misreads, Gemini marking, notification.
- Settings: theme, daily reminder (time picker), Wi-Fi only, backup save and restore (merge, never deletes), API key behind the password (starts "password", must be changed on first use, stored as a PBKDF2 hash; key encrypted with Android Keystore), model name. About screen with the FPSC statement.
- Database upgraded to version 2 automatically (old progress kept).
- Signing: same key as 0.1.0 (Android debug key), backup copy in D:\Irtaza\softwares\keys\manzil-signing.keystore. Keep it: updates need the same key.

Tested by Claude on emulators (Android 16 and Android 11, made in D:\Irtaza\softwares\avd), using taps over adb and screenshots:
- Upgrade from 0.1.0 with a lesson half done: progress kept, 150-day course picked up. Lesson reopened at step 3.
- Day screen times for 150 and 365 days. Tap-a-word Urdu popup. Quiz: Next blocked until answered; wrong answer goes to revision and "My mistakes". Summary saved to notes. Go deeper. Finish marks the lesson done.
- Moved the phone date 2 days ahead: the missed question came back in Revision, answered right, moved on.
- All four games played to the end and levelled up. Practice test taken to the end with results.
- API key: wrong password refused, "password" refused as the new password, new password set, fake key saved. Checked the settings file: key encrypted, password only as a hash.
- Writing check: emulator camera photo, rotate, sent; reached Google, which refused the fake key; the app showed the error. Marking with a real key was NOT tested (no key; Claude must not use the owner's key).
- News: "No news yet" state, and a test news file showed in the planned format (test file removed).
- Dark mode (found and fixed unreadable text), reminder notification fired, alarm set with a 30-minute window. Backup saved, app data wiped, restore brought back lessons and game levels.
- Android 11: installs, opens, lesson works, no crash.
- Start time on the emulator: 1.7 to 2.1 s (slow software graphics, first start after install). The real phone did 0.3 to 0.8 s with 0.1.0; 1.0 not yet timed on a real phone.
- PC app: 10 unit tests pass (all lessons valid, course minutes right, password gate, key encrypted with Windows DPAPI, fake Gemini draft and check). Installer installs, program opens, Lessons list loads, uninstall clean. Real Gemini drafting NOT tested (no key).
- News job: 5 offline tests pass; real feeds fetched from this PC (Dawn, Tribune, BBC worked; The News feed is out of date; Al Jazeera refused this PC). The GitHub run with Gemini NOT tested (no secret yet).
Not tested: a real phone with 1.0, very large text, slow phones, the real Gemini path anywhere.

## Owner's instructions, 27 December 2026 (owner is travelling, may be away a long time)
- Owner is happy with 0.1.0. Courses must have real daily durations: 150 days x 1 hour, 100 days x 2 hours, 365 days x 20-30 minutes.
- Build the complete app in one go, plus the PC lesson-maker app with a Windows installer.
- GitHub repo is PUBLIC. Put the Android APK in a GitHub release and the PC app in its own folder/release.
- Copy the installable files to this PC's Desktop (C:\Users\STC\Desktop).
- Claude has full authority to work alone. Still: never put keys or passwords in the repo or app.
- GitHub CLI 2.108.0 is in D:\Irtaza\softwares\gh (SHA-256 checked).
- Owner is turning on virtualization in BIOS so the Android emulator can be used for testing. (After a restart on 27 December, it was still OFF.)
- Public repo created: https://github.com/irtaza1849/manzil (Claude's .claude skills are kept out of it).
- API key design (owner's request): Settings page has "Add / change API key". It first asks for a password, which starts as "password". The owner can change that password later in Settings; store only a hash, never the plain password. Then the owner pastes the Gemini key.
  - PC app: saving the key stores it encrypted on the PC (Windows DPAPI) and, if GitHub CLI is signed in, also updates the GitHub secret GEMINI_API_KEY used by the daily news job.
  - Android app: saving the key stores it encrypted on that phone (Android Keystore).
  - The key never goes in code, in Git, in the APK or in chat. Claude never types it in anywhere (owner asked; Claude declined: entering real API keys is not allowed for Claude). Owner adds it on the phone (Settings), in GitHub secrets, or in the PC app.
  - Gemini facts (aistudio.google.com docs, 27 Dec 2026): keys made since 28 May 2026 are "auth keys" and may start "AQ."; they can take ~1 minute to activate. Free-tier models include gemini-helium (text+image), gemini-3.8-flash, gemini-3.5-flash-lite. Endpoint: POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent, header x-goog-api-key. Model is a setting in both apps.

## Step 3 status (version 0.1.0)
- Release APK: release\Manzil-0.1.0.apk (1.1 MB), signed with the debug key.
- Test phone: Tecno CM6, Android 16 (API 36), 1080x2436. Connected with USB debugging; adb is in D:\Irtaza\softwares\Android\Sdk\platform-tools.
- Tested and working on that phone (by Claude, using taps over adb):
  - App opens with no crash. Cold start 0.3 to 0.8 seconds (Android's own measure).
  - Home, course road, all 9 lesson steps, recall reveal, ordering activity, quiz (wrong and right answers, explanations), summary score (4 of 5 shown correctly), sources, Finish.
  - Force-closed the app mid-activity and mid-quiz: it reopened at the same step and question, with answers kept.
  - Finish marks Day 1 done (gold milestone; home says "1 day travelled, 149 to go"). Progress kept after installing an update.
  - Back button: lesson to road, road to home.
- Fixed after testing: progress bar track was lavender (now brand colours); "1 days" wording.
- Not tested yet: dark mode, the "Open link" buttons, a slow or old phone, very large text size.
- Note: this phone uses a custom system font (handwriting style), and the app follows it. Bundling our own font is a design decision for later.
- Screens: Home (road progress, continue card), course road (150 days), lesson player (goal, recall, idea, timeline, order activity, example, quiz, summary, sources).
- Saving: Room database (manzil.db). Every tap saves step, question, answers and the open screen. App reopens at the same screen, step and question.
- Lesson 1: content\lessons\l001.json, "The Lahore Resolution, 1940". Needs owner review. Facts from Wikipedia; one date conflict is marked "Needs review".
- Theme: app\src\main\java\com\irtaza\manzil\ui\theme\ManzilTheme.kt holds all colours, type, spacing, shapes and motion.
- Not done yet: Urdu text, word meanings, spaced revision, backup file, app icon for all launchers (uses the logo PNG), signing key of our own.

## How to build
- Versions: Android Gradle Plugin 9.5.3, Gradle 9.9.4, Kotlin compose plugin 2.5.0, KSP 2.3.16, Compose BOM 2026.12.00, Room 2.8.5, compileSdk 37.2, minSdk 24.
- In Git Bash: set JAVA_HOME, ANDROID_HOME and GRADLE_USER_HOME (see below), then `./gradlew assembleRelease`.

## Owner's accounts
- GitHub: https://github.com/irtaza1849/manzil (public). Releases: https://github.com/irtaza1849/manzil/releases
- Git commits here use name "irtaza1849" and a GitHub no-reply address, set for this folder only.

## Steps
1. CHECK: done 27 December 2026, results below.
2. SETUP: list what must be installed, with sizes and official links. Ask the owner before installing or downloading anything.
3. FIRST WORKING APP: Kotlin, Jetpack Compose, Material 3 and Room. Build only:
   - Home, course road, lesson player and quiz
   - Lesson 1, with sources, stored as JSON separate from the code
   - Exact resume and automatic saving
   - Fully offline, with no loading screens
   - Colours, type, spacing and motion in one theme file, so the final design can be applied later

   Build the APK, help the owner install it on their phone, then stop so they can test it.
4. CONTINUE IN SMALL PIECES: follow the plan's build order. After each piece: build, test, say briefly what works and what doesn't, and wait for approval.

## Owner's rules
- Work only inside this folder. Never delete the owner's files without asking.
- Use Git and save a version after each working piece.
- Everything must be free. Never ask for an API key or password in chat.
- Do not invent facts, news or past papers. Mark uncertain facts "Needs review".
- Do not say something works unless it was tested.
- Simple English and short replies. If a decision is needed, ask one question and recommend an answer.
- The logo is final. Another AI is designing the UI; its screenshots will go in a "design" folder.

## This PC
Read from Windows System Information and folder names. No commands were run.
- Windows 11 Pro 64-bit, build 22000
- Intel Core i5-7500 (4 cores), 16 GB RAM, AMD Radeon RX 5600 XT
- Free space: C: 49 GB, D: 155 GB, E: 290 GB
- Git and Python 3.11: installed in E:\Irtaza\tools
- Android Studio: not found
- Android SDK: not found in the usual place
- Java: not found (no Java folder in Program Files, no JAVA_HOME)

## Known problems and notes
- The processor is one generation below Google's current minimum for Android Studio (8th generation Intel). Expected to work, but not tested.
- Virtualization is now on (BIOS changed 27 December). Emulator works (WHPX).
- C: has the least space. Suggestion: keep the Android SDK and Gradle cache on D: or E:. The owner has not decided yet.
- Confirmed by commands on 27 December 2026: Git 2.56.1, Python 3.11.9, Java not installed (not on PATH, no JAVA_HOME).
- Plugins: none enabled on the owner's Claude account, and none installed locally. No .claude folder was found in E:\Irtaza\tryv-app. This session only has the built-in Anthropic tools.

## Design skills (installed 27 December 2026, for this project only)
- In .claude\skills (12 MB), listed in skills-lock.json. Installed with `npx skills add`. Nothing was installed outside this folder, apart from npm's download cache.
- Hallmark (nutlope/hallmark), Impeccable (pbakaus/impeccable), Unslop (heydamir/unslop), and Emil Kowalski's set (emilkowalski/skills, 18 skills; some are iOS or Expo only and won't be used).
- Impeccable usage data is off: .impeccable\config.json has "telemetry": false.
- Security scans on skills.sh show only low-risk warnings. Main risk: the skills read web pages, which could contain hidden instructions.
- Owner chose not to install: Astryx, Hairline, 21st.dev MCP (web only), Decepticon (hacking tool).
- Most of these skills are written for websites. Use them for design review and the theme file, not as Android code.

## Step 2: install list (waiting for the owner's yes)
- Android Studio Rabbit 3 | 2026.2.3 Patch 1, Windows .exe, 1.5 GB: https://developer.android.com/studio. It includes its own Java (JetBrains Runtime), so Java is not installed separately.
- Android SDK parts, downloaded by Android Studio's setup: Platform-Tools, Build-Tools, one Android platform. Sizes are shown in the SDK Manager before download. Needs review.
- Gradle, Kotlin, Compose and Room are downloaded automatically on the first build. Size not published. Needs review.
- Not needed: the emulator (virtualization is off).
- Decided by the owner (27 December 2026): put the Android SDK and the Gradle download cache in D:\Irtaza\softwares. Create the folder during Android Studio setup.
- Done 27 December 2026: Android Studio Rabbit 3 Patch 1 .zip downloaded from Google (SHA-256 matched) and unpacked to D:\Irtaza\softwares\android-studio. Its Java is OpenJDK 25.0.4.1.
- User environment variables set: ANDROID_HOME=D:\Irtaza\softwares\Android\Sdk, GRADLE_USER_HOME=D:\Irtaza\softwares\gradle, JAVA_HOME=D:\Irtaza\softwares\android-studio\jbr.
- Downloaded zip kept in D:\Irtaza\softwares\downloads (1.5 GB). Can be deleted once setup works; ask the owner first.
- Waiting: the owner finishes Android Studio's setup wizard and accepts the SDK licence (SDK folder D:\Irtaza\softwares\Android\Sdk).
