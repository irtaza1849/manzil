package com.irtaza.manzil.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerTest {
    private fun subject(id: String, priority: Int, vararg mods: Pair<String, List<String>>) = Subject(
        id, "navy", id, "", "", "", listOf("basic", "intermediate"), priority, true, "",
        mods.mapIndexed { i, (level, lessons) -> Module("$id-m$i", "M$i", level, lessons) })

    private val catalog = Catalog(
        listOf(Section("navy", "Navy", "", "", 1, "#000000")),
        listOf(Level("basic", "Basic", 1), Level("intermediate", "Intermediate", 2), Level("advanced", "Advanced", 3)),
        listOf(
            subject("ror", 1, "intermediate" to listOf("r3"), "basic" to listOf("r1", "r2")),
            subject("orbit", 2, "basic" to listOf("o1"), "intermediate" to listOf("o2", "o3")),
        ),
        emptyList(),
    )
    private fun course(kind: String, perDay: Int = 2, days: Int = 10, levels: List<String> = emptyList()) =
        Course("c", "navy", "C", "", kind, emptyList(), levels, days, perDay, DayPlan(30, 10, 5, 0), 0, 1)

    private val planner = Planner(catalog) { true }

    @Test fun fixedInterleavesSubjectsInLevelOrder() =
        assertEquals(listOf("r1", "o1", "r2", "o2", "r3", "o3"), planner.syllabus(course("fixed")))

    @Test fun ladderFinishesBasicsBeforeIntermediate() =
        assertEquals(listOf("r1", "o1", "r2", "r3", "o2", "o3"), planner.syllabus(course("ladder")))

    @Test fun daysTakeLessonsPerDay() {
        val c = course("ladder")
        assertEquals(listOf("r1", "o1"), planner.lessonsForDay(c, 1))
        assertEquals(listOf("r2", "r3"), planner.lessonsForDay(c, 2))
        assertEquals(emptyList<String>(), planner.lessonsForDay(c, 4))
    }

    @Test fun cycleStudiesOneSubjectADay() {
        val c = course("cycle", perDay = 1)
        assertEquals(listOf("r1"), planner.lessonsForDay(c, 1))
        assertEquals(listOf("o1"), planner.lessonsForDay(c, 2))
        assertEquals(listOf("r2"), planner.lessonsForDay(c, 3))
        assertEquals("ror", planner.subjectOfDay(c, 3)?.id)
        assertTrue(planner.isTestDay(c, 7))
    }

    @Test fun revisionCoursesHaveNoNewLessonsButSeeEverything() {
        val c = course("revision", days = 7)
        assertEquals(emptyList<String>(), planner.lessonsForDay(c, 1))
        assertEquals(6, planner.lessonsSoFar(c, 1).size)
        assertTrue(planner.isTestDay(c, 1))
    }

    @Test fun unpublishedLessonsAreSkipped() {
        val p = Planner(catalog) { it != "o1" }
        assertEquals(listOf("r1", "o2", "r2", "o3", "r3"), p.syllabus(course("fixed")))
    }

    @Test fun levelFilterKeepsOnlyChosenLevels() =
        assertEquals(listOf("r1", "o1", "r2"), planner.syllabus(course("fixed", levels = listOf("basic"))))
}
