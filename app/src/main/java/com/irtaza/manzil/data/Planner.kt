package com.irtaza.manzil.data

/**
 * Turns a course (data) into an ordered syllabus and daily lessons.
 *
 * fixed    - subjects interleaved lesson by lesson (mixed practice), in module order
 * ladder   - all basic lessons first (interleaved), then intermediate, then advanced
 * cycle    - day d studies one subject, in rotation (weekly or monthly courses)
 * revision - no new lessons: due revision, mixed recall and mock tests
 */
class Planner(private val catalog: Catalog, private val published: (String) -> Boolean) {

    fun subjectsFor(course: Course): List<Subject> {
        val chosen = if (course.subjects.isEmpty()) catalog.subjectsIn(course.section)
        else course.subjects.mapNotNull { catalog.subject(it) }.filter { it.enabled }
        return chosen.sortedBy { it.priority }
    }

    private fun lessonsOf(s: Subject, course: Course, level: String? = null): List<String> =
        s.modules.filter { (course.levels.isEmpty() || it.level in course.levels) && (level == null || it.level == level) }
            .sortedBy { catalog.levelOrder(it.level) }
            .flatMap { it.lessons }.filter(published)

    private fun interleave(lists: List<List<String>>): List<String> {
        val out = ArrayList<String>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) lists.forEach { l -> l.getOrNull(i)?.let(out::add) }
        return out
    }

    /** Every lesson of the course in teaching order. */
    fun syllabus(course: Course): List<String> {
        val subs = subjectsFor(course)
        return when (course.kind) {
            "revision" -> emptyList()
            "ladder" -> catalog.levels.flatMap { lv -> interleave(subs.map { lessonsOf(it, course, lv.id) }) }
            "cycle" -> (1..course.days).flatMap { lessonsForDay(course, it) }
            else -> interleave(subs.map { lessonsOf(it, course) })
        }.distinct()
    }

    fun lessonsForDay(course: Course, day: Int): List<String> {
        if (course.lessonsPerDay <= 0 || day < 1) return emptyList()
        return when (course.kind) {
            "revision" -> emptyList()
            "cycle" -> {
                val subs = subjectsFor(course).filter { lessonsOf(it, course).isNotEmpty() }
                if (subs.isEmpty()) emptyList() else {
                    val s = subs[(day - 1) % subs.size]
                    val visit = (day - 1) / subs.size
                    lessonsOf(s, course).drop(visit * course.lessonsPerDay).take(course.lessonsPerDay)
                }
            }
            else -> syllabus(course).drop((day - 1) * course.lessonsPerDay).take(course.lessonsPerDay)
        }
    }

    /** Lessons the learner has met in this course up to and including [day] (for revision courses: the whole section). */
    fun lessonsSoFar(course: Course, day: Int): List<String> =
        if (course.kind == "revision") subjectsFor(course).flatMap { lessonsOf(it, course) }
        else (1..day).flatMap { lessonsForDay(course, it) }

    fun subjectOfDay(course: Course, day: Int): Subject? =
        if (course.kind != "cycle") null else lessonsForDay(course, day).firstOrNull()?.let(catalog::subjectOf)

    /** Weekly courses test on day 7 (and every 7th day); pre-test revision has a mock every day. */
    fun isTestDay(course: Course, day: Int) =
        (course.kind == "cycle" && day % 7 == 0) || (course.kind == "revision" && course.days <= 10)

    fun isWritingDay(course: Course, day: Int) = course.writingEvery > 0 && day % course.writingEvery == 0
}

/**
 * Revision scheduler: Leitner boxes with the plan's fixed intervals (1, 3, 7, 16, 35 days)
 * plus an SM-2 style ease factor. Ease orders the queue (hardest first) and lets a card that
 * is answered fast and has been easy jump one box. A miss goes back to box 0.
 */
object Scheduler {
    val INTERVALS = listOf(1L, 3L, 7L, 16L, 35L)
    const val START_EASE = 250
    const val MIN_EASE = 130

    data class Card(val stage: Int, val ease: Int, val due: Long, val misses: Int)

    fun missed(old: Card?, today: Long): Card =
        Card(0, maxOf(MIN_EASE, (old?.ease ?: START_EASE) - 20), today + INTERVALS[0], (old?.misses ?: 0) + 1)

    /** Returns the next card, or null when the item has passed its last box (learned). */
    fun reviewed(c: Card, correct: Boolean, fast: Boolean, today: Long): Card? {
        if (!correct) return missed(c, today)
        val ease = minOf(330, c.ease + if (fast) 15 else 0)
        val jump = if (fast && ease >= 280) 2 else 1
        val next = c.stage + jump
        if (next >= INTERVALS.size) return null
        return Card(next, ease, today + INTERVALS[next], c.misses)
    }

    /** Due items, hardest first, then mixed across lessons so one topic does not repeat back to back. */
    fun <T> order(items: List<T>, ease: (T) -> Int, group: (T) -> String): List<T> {
        val byGroup = items.sortedBy(ease).groupBy(group).values.map { ArrayDeque(it) }
        val out = ArrayList<T>()
        while (byGroup.any { it.isNotEmpty() }) byGroup.forEach { q -> q.removeFirstOrNull()?.let(out::add) }
        return out
    }
}
