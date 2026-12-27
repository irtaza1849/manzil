# Manzil (منزل): project plan

Share this file with any AI working on the project. If another instruction conflicts with it, ask the owner.

## 1. Purpose
A private Android study app for the owner and a few friends in Pakistan preparing for the CSS exam (FPSC). It takes beginners to a strong foundation over 2-3 years. It supports books, essay practice and past papers; it does not replace them.

- Tagline: "Manzil: one step closer every day"
- Not on the Play Store. No ads, payments, public chat or leaderboards.
- Not affiliated with FPSC. Say so in the About screen.
- Must be completely free to run.

## 2. Principles
1. The phone always shows saved content. The internet works only in the background.
2. No loading screens for lessons, tests or games.
3. Every tap is saved immediately. Updates never erase progress, notes or answers.
4. Facts need sources. Uncertain facts are marked "Needs review".
5. Encourage, never shame. No lives, penalties or guilt messages.
6. It must run smoothly on the slowest phone in the group.

## 3. Brand
- Logo: four rising layers with a flame (Manzil-logo.svg)
- Deep green #144D36, warm off-white #F6F4EE, gold #D9B253
- Gold is for achievements and the destination only
- Idea: a road with milestones, e.g. "42 days travelled, 108 to go"
- Light and dark mode. English, with Urdu in Nastaliq, right-to-left

## 4. Courses
- 100 days, 2 hours a day
- 150 days, 1 hour a day (built first)
- 365 days, 20-30 minutes a day
- Subject courses
  - Compulsory: English Essay, Precis and Composition, General Science and Ability, Current Affairs, Pakistan Affairs, Islamic Studies or Comparative Religion
  - Optional: Economics, Governance and Public Policies, History of Pakistan and India, Urdu Literature, Philosophy, Geography, Psychology, Physics

Several courses can run at once. Each resumes at the exact lesson, step and question. Progress is saved by courseId + lessonId. Courses share lesson units, so nothing is written twice.

## 5. Lessons
Split into 5-8 minute interactive units: goal, recall, one idea, visual, activity, Pakistani example, quiz, summary, sources.

- Activities: match, order, label a map, fill a gap, read a chart, fix a mistake, short written answer
- "Go deeper": detailed notes, tables, charts and a CSS-style question
- Personal notes: key points, my mistakes, my highlights. Editable and never overwritten.
- Tap a difficult word to see its Urdu meaning
- Missed questions return after 1, 3, 7, 16 and 35 days
- A 1-hour day: 35 min lessons, 10 revision, 10 games, 5 news. Once or twice a week, writing replaces games and news.

## 6. Games
Every game teaches CSS material or an exam skill. Levels: 1-3 recognise, 4-6 recall, 7-8 faster and mixed, 9-10 CSS-style use.

- First version: timeline ordering, word builder, mental maths, memory palace
- Later: map recall, matching pairs, fix the sentence, logic puzzles, build the argument, flash and redraw, what changed, picture links, page recall
- Do not claim that games raise IQ or create photographic memory

## 7. Tests
Lesson quizzes first. Later: topic tests, weekly tests, MPT practice and timed mocks, with score, accuracy, time, weak topics and next action. Never invent past papers.

## 8. Handwriting check
1. Photo check: straighten, reject blurry pages
2. OCR: type the words exactly as written, without fixing any mistakes
3. User compares the photo and text, and fixes only misread words
4. AI checks grammar, spelling, structure, argument and facts
5. Marked result, suggestions and an estimated score

Each page is a job in a queue that continues after internet loss or a used-up limit. The user is notified when it is ready. English only at first.

## 9. News
Up to 5 national and 5 international stories each morning: short original summary, why it matters for CSS, key terms, one question, source, date and link. Never copy article text. Offline, show the last saved news with its date.

## 10. Free technical setup
| Part | Choice |
|---|---|
| App | Native Android: Kotlin, Jetpack Compose, Material 3, Room |
| Lesson generation | Windows PC program using the Gemini free tier |
| Lesson storage | GitHub repository, downloaded by the app |
| Daily news | GitHub scheduled job |
| Photos | Wikimedia Commons, with credit |
| Charts and maps | Drawn from sourced data |
| Progress | On the phone, with a backup file |
| Handwriting AI | Each user's own free Gemini key, stored encrypted on their phone |
| Sharing | APK file |

- Free limits can change, so the AI service must be easy to replace.
- Free-tier Gemini content may be used and reviewed by Google. Tell users, and keep names off pages.
- Never put a shared API key in the app or in GitHub.
- PC pipeline: collect sources > draft > visuals and quiz > fact check > owner approves > publish

## 11. Performance targets
- Opens in under 2 seconds on the slowest phone
- No visible stutter in scrolling or animation
- First 7 lessons included in the app
- Next 7 days download in the background on Wi-Fi
- Nothing lost if the app closes suddenly

## 12. Build order
1. Design approved
2. First 7 lessons written and checked
3. App core: lessons, quizzes, resume, backup, reminders
4. Owner uses it for two weeks
5. Revision and four games
6. News
7. Handwriting check
8. E-book library, tests, speaking
9. Share with friends

## 13. Who does what
| Job | Who |
|---|---|
| Plan, app code, final review | Claude |
| UI design | Another design AI, reviewed by Claude |
| Lesson drafts, OCR | Gemini |
| Logic checks, second opinions | DeepSeek |
| Approving facts, designs and releases | Owner |

Only one AI edits the app code.

## 14. Still open
- PC memory and storage
- Oldest phone in the group
- Final optional subjects
