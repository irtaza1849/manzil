"""Writes the hand-made starter lessons (l002-l010) as JSON into content/lessons.

Facts were checked against the sources listed in each lesson on 27 December 2026.
Every lesson is marked "Needs owner review".
Run: python tools/write_lessons.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "content" / "lessons"
REVIEW = "Needs owner review. Written by Claude on 27 December 2026 from the sources listed at the end."
SKILL_REVIEW = "Needs owner review. A skills lesson written by Claude on 27 December 2026; it teaches a method, not outside facts."


def q(question, options, answer, explain):
    return {"q": question, "options": options, "answer": answer, "explain": explain}


LESSONS = [
    {
        "id": "l002",
        "title": "Allama Iqbal's Allahabad Address, 1930",
        "subject": "Pakistan Affairs",
        "minutes": 7,
        "review": REVIEW,
        "glossary": [
            {"word": "address", "urdu": "خطبہ", "meaning": "A formal speech."},
            {"word": "consolidated", "urdu": "متحد", "meaning": "Joined together into one."},
            {"word": "amalgamated", "urdu": "ضم", "meaning": "Merged or combined."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will be able to say where and when Allama Iqbal gave his Allahabad Address, which areas he named, and why the address matters."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "From yesterday: what did the Lahore Resolution of 1940 ask for?",
             "answer": "That Muslim-majority areas in the North-Western and Eastern zones of India be grouped into \"Independent States\"."},
            {"type": "idea", "title": "One big idea",
             "body": "In December 1930, Allama Muhammad Iqbal gave his presidential address at the 21st annual session of the All-India Muslim League, held at Allahabad in the United Provinces.\n\nHe said he would like to see the Punjab, the North-West Frontier Province, Sindh and Baluchistan amalgamated into a single state. He called it a consolidated North-West Indian Muslim State.\n\nThis was ten years before the Lahore Resolution. It is often described as one of the first clear statements of the ideas later called the Two-Nation Theory."},
            {"type": "timeline", "title": "See it on a timeline", "items": [
                {"year": "1930", "text": "Iqbal's Allahabad Address names the north-western Muslim-majority provinces."},
                {"year": "1933", "text": "Choudhary Rahmat Ali proposes the name \"Pakistan\"."},
                {"year": "1940", "text": "The Lahore Resolution is adopted."},
            ]},
            {"type": "order", "title": "Activity: put them in order",
             "prompt": "Tap the events from earliest to latest.",
             "items": ["The Allahabad Address", "The name \"Pakistan\" is proposed", "The Lahore Resolution"]},
            {"type": "example", "title": "A Pakistani example",
             "body": "Look at a map of Pakistan's provinces today: Punjab, Khyber Pakhtunkhwa (the old North-West Frontier Province), Sindh and Balochistan. These are the same four areas Iqbal named in 1930."},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("Where did Allama Iqbal give the address?", ["Lahore", "Allahabad", "Aligarh", "Delhi"], 1,
                  "He spoke at Allahabad, in the United Provinces."),
                q("At whose session did he speak?", ["Indian National Congress", "All-India Muslim League", "Khilafat Committee", "Unionist Party"], 1,
                  "It was the 21st annual session of the All-India Muslim League; Iqbal was its president."),
                q("Which of these was NOT one of the areas he named?", ["Punjab", "Sindh", "Bengal", "Baluchistan"], 2,
                  "He named the Punjab, the North-West Frontier Province, Sindh and Baluchistan. Bengal was not in the list."),
                q("In which year was the address given?", ["1930", "1933", "1940", "1947"], 0,
                  "December 1930. (Sources give 29 or 30 December; see Needs review.)"),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "Allahabad, December 1930: Iqbal's presidential address to the Muslim League.",
                "He proposed joining the Punjab, NWFP, Sindh and Baluchistan into one state.",
                "It came ten years before the Lahore Resolution.",
            ]},
            {"type": "deeper", "title": "Go deeper",
             "body": "Compare the two documents: Iqbal (1930) spoke of one north-western Muslim state; the Lahore Resolution (1940) spoke of \"Independent States\" in both the North-Western and the Eastern zones. Notice how the idea grew to include the east.",
             "cssQuestion": "Trace the development of the demand for a separate Muslim homeland from 1930 to 1940. (CSS-style practice question, not a past paper.)"},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Allahabad Address (Wikipedia)", "url": "https://en.wikipedia.org/wiki/Allahabad_Address", "note": "Read 27 December 2026."},
                {"title": "Needs review: exact date", "url": "", "note": "The same page gives both 29 and 30 December 1930. Check a textbook."},
            ]},
        ],
    },
    {
        "id": "l003",
        "title": "What is a précis?",
        "subject": "English Precis and Composition",
        "minutes": 7,
        "review": SKILL_REVIEW,
        "glossary": [
            {"word": "précis", "urdu": "خلاصہ", "meaning": "A short summary that keeps the main ideas of a passage."},
            {"word": "concise", "urdu": "مختصر", "meaning": "Short and clear, without extra words."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will know what a précis is, how it differs from a paraphrase, and the five steps to write one."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "Think of the last article you read. Can you say its main point in one sentence?",
             "answer": "If you can, you already have the core skill of précis writing: finding the main idea."},
            {"type": "idea", "title": "One big idea",
             "body": "A précis is a short, clear summary of a passage in your own words. It keeps the main ideas and the author's tone, and drops examples, repetition and decoration.\n\nA paraphrase says the same thing in different words and is about as long as the original. A précis is much shorter, often about one third of the original length.\n\nFive steps: 1) Read the passage twice. 2) Find the main idea and the supporting points. 3) Write a rough draft in your own words. 4) Cut extra words and check the length. 5) Give it a short title."},
            {"type": "order", "title": "Activity: order the steps",
             "prompt": "Tap the steps of writing a précis in the right order.",
             "items": ["Read the passage twice", "Find the main idea and key points", "Write a rough draft in your own words", "Cut extra words and check the length", "Add a short title"]},
            {"type": "example", "title": "A Pakistani example",
             "body": "Original: \"Lahore, the capital of Punjab, is famous for its Mughal buildings, its food streets and its love of poetry, and every year thousands of visitors come from across Pakistan to see the Badshahi Mosque and the Lahore Fort.\"\n\nPrécis: \"Lahore attracts many visitors with its Mughal heritage, food and culture.\""},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("What does a précis keep?", ["Every example", "The main ideas and tone", "The author's exact sentences", "Only the title"], 1,
                  "A précis keeps the main ideas and tone, in your own words."),
                q("How is a précis different from a paraphrase?", ["It is longer", "It is much shorter", "It copies the original", "There is no difference"], 1,
                  "A paraphrase is about as long as the original; a précis is much shorter."),
                q("Which should you usually remove in a précis?", ["The main idea", "Repetition and examples", "The author's point of view", "The conclusion"], 1,
                  "Cut repetition, examples and decoration; keep the main points."),
                q("What is the last step?", ["Read the passage", "Write a short title", "Copy key sentences", "Add new ideas"], 1,
                  "Finish with a short title that shows the main idea."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "A précis is a short summary in your own words.",
                "Keep main ideas and tone; drop examples and repetition.",
                "Often about one third of the original length.",
                "Read, find the idea, draft, cut, title.",
            ]},
            {"type": "deeper", "title": "Go deeper",
             "body": "Practise daily: take one newspaper editorial paragraph and reduce it to one third. Count the words before and after.",
             "cssQuestion": "Make a précis of a 300-word passage of your choice and suggest a suitable title. (Practice task.)"},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Skills lesson", "url": "", "note": "Teaches a writing method; it contains no outside facts. Check the CSS syllabus on the FPSC website for the exact paper format."},
            ]},
        ],
    },
    {
        "id": "l004",
        "title": "The cell: the unit of life",
        "subject": "General Science and Ability",
        "minutes": 7,
        "review": REVIEW,
        "glossary": [
            {"word": "cell", "urdu": "خلیہ", "meaning": "The smallest unit of a living thing."},
            {"word": "nucleus", "urdu": "مرکزہ", "meaning": "The part of a cell that holds its chromosomes."},
            {"word": "organism", "urdu": "جاندار", "meaning": "A living thing."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will know what a cell is, the two main types of cells, and what the nucleus and mitochondria do."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "Name one thing all living things have in common.",
             "answer": "All living things are made of one or more cells."},
            {"type": "idea", "title": "One big idea",
             "body": "The cell is the basic unit of structure and function of all living things.\n\nThere are two main types. Prokaryotes are single-celled and include bacteria. Eukaryotes have a nucleus; they include plants and animals, and some single-celled life.\n\nInside a eukaryotic cell, the nucleus houses the chromosomes (the DNA). Mitochondria produce the cell's energy through respiration.\n\nCells were discovered by Robert Hooke in 1665. Cell theory says: all organisms are made of cells; the cell is the basic unit of structure and function; and all cells come from earlier cells."},
            {"type": "timeline", "title": "See it on a timeline", "items": [
                {"year": "1665", "text": "Robert Hooke discovers and names cells."},
                {"year": "1838-1839", "text": "Schleiden and Schwann develop cell theory."},
            ]},
            {"type": "order", "title": "Activity: from small to big",
             "prompt": "Tap from the smallest to the largest.",
             "items": ["Chromosome", "Nucleus", "Cell", "Plant"]},
            {"type": "example", "title": "A Pakistani example",
             "body": "When yoghurt (dahi) is made at home, bacteria turn milk into dahi. Each of those bacteria is a single prokaryotic cell. The milk itself came from a cow, made of trillions of eukaryotic cells."},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("Who discovered cells in 1665?", ["Louis Pasteur", "Robert Hooke", "Charles Darwin", "Isaac Newton"], 1, "Robert Hooke discovered and named cells in 1665."),
                q("Bacteria are…", ["Eukaryotes", "Prokaryotes", "Viruses", "Plants"], 1, "Bacteria are prokaryotes: single-celled, with no nucleus."),
                q("What does the nucleus house?", ["Chromosomes", "Water only", "Mitochondria", "The cell wall"], 0, "The nucleus houses the cell's chromosomes."),
                q("What do mitochondria do?", ["Store water", "Produce energy", "Make the cell wall", "Copy chromosomes"], 1, "Mitochondria produce energy through respiration."),
                q("Which is part of cell theory?", ["All cells come from earlier cells", "Cells appear from nothing", "Only animals have cells", "Cells were found in 1947"], 0, "Cell theory: all cells come from pre-existing cells."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "The cell is the basic unit of life.",
                "Prokaryotes (e.g. bacteria) and eukaryotes (e.g. plants, animals).",
                "Nucleus: chromosomes. Mitochondria: energy.",
                "Hooke, 1665. Cell theory: Schleiden and Schwann.",
            ]},
            {"type": "deeper", "title": "Go deeper",
             "body": "Make a two-column table: prokaryote vs eukaryote. Rows: nucleus, size, examples, single or many cells.",
             "cssQuestion": "Differentiate between prokaryotic and eukaryotic cells with examples. (CSS-style practice question.)"},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Cell (biology) (Wikipedia)", "url": "https://en.wikipedia.org/wiki/Cell_(biology)", "note": "Read 27 December 2026."},
            ]},
        ],
    },
    {
        "id": "l005",
        "title": "The first revelation",
        "subject": "Islamic Studies",
        "minutes": 7,
        "review": REVIEW,
        "glossary": [
            {"word": "revelation", "urdu": "وحی", "meaning": "A message from God to a prophet."},
            {"word": "cave", "urdu": "غار", "meaning": "A hollow place in a hill or mountain."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will know when and where the first revelation came to the Prophet Muhammad (peace be upon him), through which angel, and which verses were revealed first."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "In which city was the Prophet (peace be upon him) born?",
             "answer": "Makkah (Mecca)."},
            {"type": "idea", "title": "One big idea",
             "body": "Muslims generally believe the first revelation came in 610 CE. The Prophet Muhammad (peace be upon him) was on a retreat in the Cave of Hira, on Jabal al-Nour near Makkah.\n\nThe angel Jibreel (Gabriel) came to him and said, \"Read.\" He replied that he could not read. Then the first lines of chapter 96 of the Quran, Surah Al-Alaq, were revealed: verses 1 to 5."},
            {"type": "order", "title": "Activity: the place, from big to small",
             "prompt": "Tap from the largest place to the smallest.",
             "items": ["Makkah", "Jabal al-Nour", "Cave of Hira"]},
            {"type": "example", "title": "A Pakistani example",
             "body": "Many Pakistani pilgrims on Umrah or Hajj climb Jabal al-Nour to see the Cave of Hira. The first word revealed, \"Read\" (Iqra), is why so many schools and libraries in Pakistan carry the name Iqra."},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("Where did the first revelation come?", ["Cave of Thawr", "Cave of Hira", "Masjid al-Haram", "Madinah"], 1, "In the Cave of Hira on Jabal al-Nour, near Makkah."),
                q("Which angel brought it?", ["Mikail", "Israfil", "Jibreel (Gabriel)", "Izrail"], 2, "The angel Jibreel (Gabriel)."),
                q("Which surah's first verses came first?", ["Al-Fatiha", "Al-Baqarah", "Al-Alaq (96)", "Al-Ikhlas"], 2, "The first lines of chapter 96, Surah Al-Alaq (verses 1-5)."),
                q("What was the first word?", ["Pray", "Read", "Believe", "Write"], 1, "The angel said, \"Read.\""),
                q("In which year (CE) do Muslims generally date it?", ["570", "610", "622", "632"], 1, "It is generally dated to 610 CE."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "610 CE, Cave of Hira, Jabal al-Nour near Makkah.",
                "Brought by the angel Jibreel (Gabriel).",
                "Surah Al-Alaq (96), verses 1 to 5.",
                "First word: \"Read\" (Iqra).",
            ]},
            {"type": "deeper", "title": "Go deeper",
             "body": "Read Surah Al-Alaq verses 1-5 with a translation and note what they say about knowledge and the pen.",
             "cssQuestion": "Discuss the importance of knowledge in Islam in the light of the first revelation. (CSS-style practice question.)"},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Muhammad's first revelation (Wikipedia)", "url": "https://en.wikipedia.org/wiki/Muhammad%27s_first_revelation", "note": "Read 27 December 2026."},
                {"title": "Quran 96:1-5", "url": "https://quran.com/96", "note": "Surah Al-Alaq. The word \"Iqra\" is the Arabic of \"Read\"; please confirm with a teacher."},
            ]},
        ],
    },
    {
        "id": "l006",
        "title": "How to follow the news for CSS",
        "subject": "Current Affairs",
        "minutes": 6,
        "review": SKILL_REVIEW,
        "glossary": [
            {"word": "editorial", "urdu": "اداریہ", "meaning": "A newspaper's own opinion article."},
            {"word": "bias", "urdu": "جانبداری", "meaning": "Leaning unfairly to one side."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will have a simple daily method to follow the news and turn it into CSS notes."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "Where do you usually get your news?",
             "answer": "Whatever it is, check it against a trusted newspaper and note the date and source."},
            {"type": "idea", "title": "One big idea",
             "body": "For CSS you do not need every story. You need the important ones, understood well.\n\nA daily 15-minute method:\n1) Read the front page of one national newspaper and one international source.\n2) Pick at most three stories.\n3) For each, write: what happened, why it matters for Pakistan, two key terms, and one possible exam question.\n4) Always write the date and the source.\n5) Read one editorial a day and note the writer's argument and any bias."},
            {"type": "order", "title": "Activity: order the method",
             "prompt": "Tap the steps in order.",
             "items": ["Read one national and one international source", "Pick at most three stories", "Write what happened and why it matters", "Note the date and source"]},
            {"type": "example", "title": "Practice",
             "body": "Open the News section of this app. Each story there already follows this pattern: a short summary, why it matters, key terms and one question. Use it as a model for your own notes."},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("How many stories should you pick each day?", ["Every story", "At most three", "None", "Twenty"], 1, "Depth beats volume: at most three a day."),
                q("What must every news note include?", ["The date and source", "A photo", "Your opinion only", "Nothing"], 0, "Always note the date and source."),
                q("Why read an editorial?", ["To copy it into the exam", "To learn an argument and spot bias", "To find sports scores", "It is not useful"], 1, "Editorials show arguments; notice the writer's bias."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "15 minutes a day, at most three stories.",
                "What happened, why it matters, key terms, one question.",
                "Always note the date and source.",
                "One editorial a day; watch for bias.",
            ]},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Skills lesson", "url": "", "note": "Teaches a study method; it contains no news facts."},
            ]},
        ],
    },
    {
        "id": "l007",
        "title": "Subject-verb agreement",
        "subject": "English Precis and Composition",
        "minutes": 7,
        "review": SKILL_REVIEW,
        "glossary": [
            {"word": "singular", "urdu": "واحد", "meaning": "One person or thing."},
            {"word": "plural", "urdu": "جمع", "meaning": "More than one."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will make the verb agree with its subject, including the tricky cases examiners like."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "Which is correct: \"She go\" or \"She goes\"?",
             "answer": "\"She goes.\" A singular subject takes a singular verb."},
            {"type": "idea", "title": "One big idea",
             "body": "A singular subject takes a singular verb; a plural subject takes a plural verb.\n\nTricky cases:\n• Words between subject and verb do not change it: \"The box of books is heavy.\"\n• \"Each\", \"every\", \"everyone\", \"either\", \"neither\" are singular: \"Each of the students has a book.\"\n• With \"either…or\" and \"neither…nor\", the verb agrees with the nearer subject: \"Neither the teacher nor the students were late.\"\n• Two subjects joined by \"and\" are usually plural: \"Ali and Sara are friends.\""},
            {"type": "order", "title": "Activity: build the sentence",
             "prompt": "Tap the words to build: \"Each of the students has a book.\"",
             "items": ["Each", "of the students", "has", "a book."]},
            {"type": "example", "title": "A Pakistani example",
             "body": "Wrong: \"The team of Pakistani players are arriving today.\"\nRight: \"The team of Pakistani players is arriving today.\" (The subject is \"team\", which is singular.)"},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("Choose the correct verb: \"The list of items ___ on the desk.\"", ["are", "is", "were", "be"], 1, "The subject is \"list\" (singular), so \"is\"."),
                q("\"Everyone ___ ready.\"", ["are", "were", "is", "be"], 2, "\"Everyone\" is singular."),
                q("\"Neither the manager nor the workers ___ present.\"", ["was", "were", "is", "has"], 1, "The verb agrees with the nearer subject, \"workers\"."),
                q("\"Ali and Sara ___ cousins.\"", ["is", "are", "was", "has"], 1, "Two subjects joined by \"and\" take a plural verb."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "Singular subject, singular verb; plural subject, plural verb.",
                "Ignore words between the subject and the verb.",
                "Each, every, everyone: singular.",
                "Either/or, neither/nor: the nearer subject decides.",
            ]},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Skills lesson", "url": "", "note": "Standard English grammar rules; no outside facts."},
            ]},
        ],
    },
    {
        "id": "l008",
        "title": "Percentages made easy",
        "subject": "General Science and Ability",
        "minutes": 7,
        "review": SKILL_REVIEW,
        "glossary": [
            {"word": "percentage", "urdu": "فیصد", "meaning": "A number out of 100."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will find a percentage of a number, and a percentage increase or decrease, quickly in your head."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "What is half of 80?",
             "answer": "40. Half is the same as 50%."},
            {"type": "idea", "title": "One big idea",
             "body": "\"Per cent\" means \"out of 100\". 25% means 25 out of 100.\n\nTo find a percentage of a number: number × percentage ÷ 100. Example: 20% of 150 = 150 × 20 ÷ 100 = 30.\n\nShortcuts: 10% = divide by 10. 5% = half of 10%. 1% = divide by 100. So 15% of 200 = 20 + 10 = 30.\n\nPercentage change = (new − old) ÷ old × 100. From 50 to 60: (60 − 50) ÷ 50 × 100 = 20% increase."},
            {"type": "order", "title": "Activity: smallest to largest",
             "prompt": "Tap from the smallest value to the largest.",
             "items": ["5% of 100", "10% of 100", "25% of 100", "50% of 100"]},
            {"type": "example", "title": "A Pakistani example",
             "body": "A shirt costs Rs 2,000 and the shop gives 15% off. 10% of 2,000 is 200; 5% is 100; so 15% is 300. You pay Rs 1,700."},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("What is 20% of 150?", ["15", "20", "30", "300"], 2, "150 × 20 ÷ 100 = 30."),
                q("What is 15% of 200?", ["15", "30", "35", "300"], 1, "10% is 20, 5% is 10, total 30."),
                q("A price rises from 50 to 60. What is the increase?", ["10%", "20%", "60%", "16%"], 1, "(60 − 50) ÷ 50 × 100 = 20%."),
                q("Rs 2,000 with 15% off costs…", ["Rs 1,500", "Rs 1,700", "Rs 1,850", "Rs 300"], 1, "15% of 2,000 is 300; 2,000 − 300 = 1,700."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "Per cent means out of 100.",
                "Number × percentage ÷ 100.",
                "10%: divide by 10; 5%: half of that.",
                "Change = (new − old) ÷ old × 100.",
            ]},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Skills lesson", "url": "", "note": "Basic arithmetic; every answer can be checked with a calculator."},
            ]},
        ],
    },
    {
        "id": "l009",
        "title": "The Constitution of 1956",
        "subject": "Pakistan Affairs",
        "minutes": 7,
        "review": REVIEW,
        "glossary": [
            {"word": "constitution", "urdu": "آئین", "meaning": "The basic law of a country."},
            {"word": "abrogated", "urdu": "منسوخ", "meaning": "Officially cancelled."},
            {"word": "unicameral", "urdu": "یک ایوانی", "meaning": "Having only one house of parliament."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will know when Pakistan's first constitution was adopted and enforced, its main features, and how it ended."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "From Day 1: which two events does Pakistan Day (23 March) remember?",
             "answer": "The Lahore Resolution (1940) and Republic Day (1956)."},
            {"type": "idea", "title": "One big idea",
             "body": "The Constituent Assembly adopted Pakistan's first constitution on 29 February 1956. It was enforced on 23 March 1956.\n\nMain features: the country was named the Islamic Republic of Pakistan; it set up a parliamentary form of government; parliament had only one house, the National Assembly (unicameral); and it followed the principle of parity between East Pakistan and West Pakistan.\n\nIt did not last long. On 7 October 1958, President Iskander Mirza abrogated the constitution and imposed martial law."},
            {"type": "timeline", "title": "See it on a timeline", "items": [
                {"year": "29 Feb 1956", "text": "Constituent Assembly adopts the constitution."},
                {"year": "23 Mar 1956", "text": "The constitution comes into force."},
                {"year": "7 Oct 1958", "text": "Iskander Mirza abrogates it and imposes martial law."},
            ]},
            {"type": "order", "title": "Activity: put them in order",
             "prompt": "Tap from earliest to latest.",
             "items": ["Constitution adopted", "Constitution enforced", "Constitution abrogated"]},
            {"type": "example", "title": "A Pakistani example",
             "body": "The name \"Islamic Republic of Pakistan\" printed on your passport and on currency notes was first adopted by this constitution."},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("When was the 1956 Constitution enforced?", ["14 August 1956", "23 March 1956", "29 February 1956", "7 October 1958"], 1, "It came into force on 23 March 1956."),
                q("What form of government did it set up?", ["Presidential", "Parliamentary", "Military", "Monarchy"], 1, "A parliamentary form of government."),
                q("How many houses did parliament have?", ["One", "Two", "Three", "None"], 0, "One house, the National Assembly: unicameral."),
                q("Who abrogated it in 1958?", ["Ayub Khan", "Iskander Mirza", "Liaquat Ali Khan", "Ghulam Muhammad"], 1, "President Iskander Mirza, on 7 October 1958."),
                q("What principle linked East and West Pakistan?", ["Parity", "Majority", "Monarchy", "Separation"], 0, "The principle of parity between the two wings."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "Adopted 29 Feb 1956; enforced 23 Mar 1956.",
                "Islamic Republic of Pakistan; parliamentary; unicameral.",
                "Parity between East and West Pakistan.",
                "Abrogated by Iskander Mirza on 7 Oct 1958.",
            ]},
            {"type": "deeper", "title": "Go deeper",
             "body": "Why did it take nine years (1947-1956) to make a constitution? List the problems: representation of East and West, the role of Islam, federal powers.",
             "cssQuestion": "Critically evaluate the salient features of the 1956 Constitution and the causes of its failure. (CSS-style practice question.)"},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "1956 Constitution of Pakistan (Wikipedia)", "url": "https://en.wikipedia.org/wiki/1956_Constitution_of_Pakistan", "note": "Read 27 December 2026."},
            ]},
        ],
    },
    {
        "id": "l010",
        "title": "The water cycle",
        "subject": "General Science and Ability",
        "minutes": 6,
        "review": REVIEW,
        "glossary": [
            {"word": "evaporation", "urdu": "تبخیر", "meaning": "Water turning into vapour (gas)."},
            {"word": "condensation", "urdu": "تکثیف", "meaning": "Vapour turning back into liquid drops."},
            {"word": "precipitation", "urdu": "بارش", "meaning": "Water falling from clouds as rain, snow or hail."},
        ],
        "steps": [
            {"type": "goal", "title": "Today's goal",
             "body": "You will explain the water cycle in four steps and name what powers it."},
            {"type": "recall", "title": "Quick recall",
             "prompt": "What happens to a wet cloth left in the sun?",
             "answer": "It dries: the water evaporates into the air."},
            {"type": "idea", "title": "One big idea",
             "body": "The water cycle is powered by energy from the Sun.\n\n1) Evaporation: the Sun heats water, which turns into vapour (a gas).\n2) Transpiration: plants release water vapour into the air.\n3) Condensation: the vapour cools and forms tiny liquid droplets, making clouds.\n4) Precipitation: droplets join, grow and fall as rain, snow or hail.\n\nThe water then runs off into rivers or soaks into the ground (infiltration), and the cycle starts again."},
            {"type": "order", "title": "Activity: order the cycle",
             "prompt": "Tap the steps in order, starting from water in the sea.",
             "items": ["Evaporation", "Condensation", "Precipitation", "Runoff to rivers and the sea"]},
            {"type": "example", "title": "A Pakistani example",
             "body": "In summer, heat evaporates water from the Arabian Sea and the Bay of Bengal. Monsoon winds carry the moist air over Pakistan, where it cools, condenses into clouds and falls as monsoon rain."},
            {"type": "quiz", "title": "Quiz", "questions": [
                q("What powers the water cycle?", ["The Moon", "The Sun", "Wind only", "Volcanoes"], 1, "Energy from the Sun powers it."),
                q("Vapour cooling into droplets is called…", ["Evaporation", "Condensation", "Precipitation", "Transpiration"], 1, "Condensation forms clouds."),
                q("Rain and snow are forms of…", ["Precipitation", "Evaporation", "Infiltration", "Condensation"], 0, "They are precipitation."),
                q("Plants releasing water vapour is…", ["Runoff", "Transpiration", "Condensation", "Sublimation"], 1, "That is transpiration."),
            ]},
            {"type": "summary", "title": "Summary", "points": [
                "Powered by the Sun.",
                "Evaporation and transpiration put vapour in the air.",
                "Condensation makes clouds; precipitation brings it down.",
                "Runoff and infiltration return it to the start.",
            ]},
            {"type": "sources", "title": "Sources", "items": [
                {"title": "Water cycle (Wikipedia)", "url": "https://en.wikipedia.org/wiki/Water_cycle", "note": "Read 27 December 2026. The monsoon example is general knowledge: Needs review."},
            ]},
        ],
    },
]

SYLLABUS = ["l001", "l003", "l004", "l005", "l006", "l002", "l007", "l010", "l008", "l009"]


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for lesson in LESSONS:
        (OUT / f"{lesson['id']}.json").write_text(json.dumps(lesson, ensure_ascii=False, indent=2), encoding="utf-8")
    # Lesson 1: add glossary and a "Go deeper" step if missing.
    l1p = OUT / "l001.json"
    l1 = json.loads(l1p.read_text(encoding="utf-8"))
    l1.setdefault("glossary", [
        {"word": "resolution", "urdu": "قرارداد", "meaning": "A formal decision agreed at a meeting."},
        {"word": "sovereign", "urdu": "خودمختار", "meaning": "Fully independent, ruling itself."},
        {"word": "majority", "urdu": "اکثریت", "meaning": "The larger part of a group."},
    ])
    if not any(s["type"] == "deeper" for s in l1["steps"]):
        l1["steps"].insert(len(l1["steps"]) - 1, {
            "type": "deeper", "title": "Go deeper",
            "body": "Notice that the resolution says \"Independent States\", in the plural. Read the full text (linked in Sources) and think about what the plural might mean. Then compare it with what happened in 1947.",
            "cssQuestion": "Discuss the significance of the Lahore Resolution in the struggle for Pakistan. (CSS-style practice question.)"})
    l1p.write_text(json.dumps(l1, ensure_ascii=False, indent=2), encoding="utf-8")

    lessons = []
    for p in sorted(OUT.glob("l*.json")):
        d = json.loads(p.read_text(encoding="utf-8"))
        lessons.append({"id": d["id"], "title": d["title"], "subject": d["subject"], "minutes": d["minutes"]})
    index = {
        "version": 2,
        "updated": "2026-12-27",
        "courses": ["c150", "c100", "c365"],
        "syllabus": SYLLABUS,
        "lessons": lessons,
    }
    (ROOT / "content" / "index.json").write_text(json.dumps(index, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"wrote {len(LESSONS)} lessons, index has {len(lessons)}")


if __name__ == "__main__":
    main()
