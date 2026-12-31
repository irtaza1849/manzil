package com.irtaza.manzil.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SchedulerTest {
    private val today = 20_000L

    @Test fun intervalsAreTheSpacedSteps() = assertEquals(listOf(1L, 3L, 7L, 16L, 35L), Scheduler.INTERVALS)

    @Test fun aMissComesBackTomorrowInBoxOne() {
        val c = Scheduler.missed(null, today)
        assertEquals(0, c.stage); assertEquals(today + 1, c.due); assertEquals(1, c.misses)
        assertEquals(Scheduler.START_EASE - 20, c.ease)
    }

    @Test fun correctAnswersWalkThroughEveryBoxThenRetire() {
        var c: Scheduler.Card? = Scheduler.missed(null, today)
        val dues = mutableListOf<Long>()
        var day = today
        while (c != null) {
            day = c.due
            c = Scheduler.reviewed(c, correct = true, fast = false, today = day)
            c?.let { dues += it.due - day }
        }
        assertEquals(listOf(3L, 7L, 16L, 35L), dues)
    }

    @Test fun aWrongAnswerSendsTheCardBackToBoxOne() {
        val c = Scheduler.Card(3, 250, today, 1)
        val n = Scheduler.reviewed(c, correct = false, fast = false, today = today)!!
        assertEquals(0, n.stage); assertEquals(today + 1, n.due); assertEquals(2, n.misses); assertEquals(230, n.ease)
    }

    @Test fun fastAnswersOnEasyCardsSkipABox() {
        val c = Scheduler.Card(0, 280, today, 0)
        val n = Scheduler.reviewed(c, correct = true, fast = true, today = today)!!
        assertEquals(2, n.stage); assertEquals(today + 7, n.due); assertEquals(295, n.ease)
    }

    @Test fun easeHasAFloorAndACeiling() {
        var c = Scheduler.Card(0, Scheduler.MIN_EASE, today, 0)
        c = Scheduler.missed(c, today)
        assertEquals(Scheduler.MIN_EASE, c.ease)
        assertEquals(330, Scheduler.reviewed(Scheduler.Card(0, 325, today, 0), true, true, today)!!.ease)
    }

    @Test fun lastBoxCorrectRetires() = assertNull(Scheduler.reviewed(Scheduler.Card(4, 250, today, 0), true, false, today))

    @Test fun orderPutsHardestFirstAndMixesTopics() {
        data class R(val id: String, val ease: Int, val g: String)
        val items = listOf(R("a1", 250, "a"), R("a2", 150, "a"), R("b1", 200, "b"), R("a3", 300, "a"))
        val out = Scheduler.order(items, { it.ease }, { it.g }).map { it.id }
        assertEquals(listOf("a2", "b1", "a1", "a3"), out)
    }
}
