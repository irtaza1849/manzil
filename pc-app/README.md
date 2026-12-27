# Manzil Studio (PC app)

The owner's Windows app for making Manzil lessons.

**Install:** run `installer/ManzilStudio-Setup-1.0.0.exe` (or download it from the GitHub release). It installs for your user only; no admin needed.

**Use:**
1. Settings: choose the Manzil folder (your copy of this repository), then "Add / change API key". The password starts as `password` and you must change it the first time. The key is encrypted with Windows. You can also send it to GitHub for the daily news job.
2. New lesson: write the topic, paste source links, "Fetch sources", "Draft lesson with AI", then "Fact-check the draft with AI".
3. Read the preview and fix anything. "Check format" must pass.
4. "Approve and publish" saves the lesson, adds it to the syllabus and uploads it. Phones download it on Wi-Fi.

**Build:** `powershell -ExecutionPolicy Bypass -File build.ps1` (runs tests, PyInstaller, Inno Setup).
**Tests:** `python -m unittest discover -s tests`

Not affiliated with FPSC. Free-tier Gemini content may be used and reviewed by Google.
