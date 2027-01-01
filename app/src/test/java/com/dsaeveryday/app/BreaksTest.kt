package com.dsaeveryday.app

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class BreaksTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val list = (1..60).map { Problem("Cat", "$it", "p$it", "p$it", "Easy", premium = false) }
    private fun rules(goal: Int) = Rules(list, Config(goal = goal, zone = zone))
    private val rules = rules(3)

    // January 2027. The day runs from 6 am to 6 am.
    private fun day(d: Int) = LocalDate.of(2027, 1, d)
    private fun at(d: Int, hour: Int = 12) = LocalDateTime.of(2027, 1, d, hour, 0).atZone(zone).toEpochSecond()
    private var next = 1
    /** Solves [n] new problems on day [d]. */
    private fun State.solve(n: Int, d: Int, r: Rules = rules) =
        r.apply(this, List(n) { Submission("p$next", "p$next", at(d) + next++) }, at(d, 13))
    private val started = State(lastProcessed = 1)

    @Test fun `a trip opens the apps only on its own days`() {
        val s = rules.planTrip(started, day(5), day(7), at(4))
        assertTrue(rules.locked(s, at(4)))
        assertTrue(rules.locked(s, at(5, 5)))
        assertFalse(rules.locked(s, at(5, 6)))
        assertFalse(rules.locked(s, at(8, 5)))
        assertTrue(rules.locked(s, at(8, 6)))
    }

    @Test fun `a trip can't start today`() = assertEquals(started, rules.planTrip(started, day(4), day(7), at(4)))

    @Test fun `a trip is at most two weeks`() =
        assertEquals(14, rules.trip(rules.planTrip(started, day(5), day(30), at(4)))!!.days)

    @Test fun `problems beyond the goal pack the trip`() {
        var s = rules.planTrip(started, day(6), day(8), at(4)).solve(3, 4)
        assertEquals(3, rules.owed(s))
        s = s.solve(2, 4)
        assertEquals(1, rules.owed(s))
        s = s.solve(4, 5)
        assertEquals(0, rules.owed(s))
        assertEquals(3, rules.goalFor(s, day(9)))
    }

    @Test fun `what wasn't packed is made up one a day`() {
        var s = rules.planTrip(started, day(5), day(6), at(4))
        assertEquals(4, rules.leftToday(s, at(7)))
        s = s.solve(3, 7)
        assertTrue(rules.locked(s, at(7)))
        s = s.solve(1, 7)
        assertFalse(rules.locked(s, at(7)))
        assertEquals(1, rules.owed(s))
        s = s.solve(4, 8)
        assertEquals(0, rules.owed(s))
        assertEquals(3, rules.leftToday(s, at(9)))
    }

    @Test fun `making up never asks for more than four a day`() {
        val four = rules(4)
        var s = four.planTrip(started, day(5), day(6), at(4))
        assertEquals(4, four.leftToday(s, at(7)))
        s = s.solve(4, 7, four).solve(4, 8, four)
        assertEquals(0, four.owed(s))
    }

    @Test fun `problems solved while away count for the trip`() =
        assertEquals(1, rules.owed(rules.planTrip(started, day(5), day(7), at(4)).solve(2, 6)))

    @Test fun `checking twice packs once`() {
        val s = rules.planTrip(started, day(6), day(9), at(4))
        val subs = List(5) { Submission("p$it", "p${it + 1}", at(4) + it) }
        val once = rules.apply(s, subs, at(4, 13))
        assertEquals(2, rules.trip(once)!!.packed)
        assertEquals(once, rules.apply(once.copy(lastProcessed = 1), subs, at(4, 13)))
    }

    @Test fun `coming back early costs only the days used`() {
        val s = rules.endBreak(rules.planTrip(started, day(5), day(9), at(4)), at(7))
        assertEquals(2, rules.owed(s))
        assertTrue(rules.locked(s, at(7)))
        val unused = rules.endBreak(rules.planTrip(started, day(5), day(9), at(4)), at(5))
        assertNull(rules.trip(unused))
    }

    @Test fun `no second trip until the last one is made up`() {
        val s = rules.planTrip(started, day(5), day(5), at(4))
        assertFalse(rules.canPlanTrip(s, at(5)))
        assertFalse(rules.canPlanTrip(s, at(6)))
        assertTrue(rules.canPlanTrip(s.solve(4, 6), at(6)))
    }

    @Test fun `changing a planned trip keeps what is packed`() {
        val s = rules.planTrip(started, day(8), day(10), at(4)).solve(5, 4)
        val moved = rules.planTrip(s, day(9), day(12), at(5))
        assertEquals(1, moved.breaks.size)
        assertEquals(2, rules.owed(moved))
        assertTrue(rules.cancelTrip(moved, at(5)).breaks.isEmpty())
    }

    @Test fun `days off open the apps and cost nothing`() {
        val s = rules.takeCare(started, day(4), 3)
        assertFalse(rules.locked(s, at(4)))
        assertFalse(rules.locked(s, at(6)))
        assertEquals(0, rules.leftToday(s, at(5)))
        assertEquals(0, rules.owed(s))
        assertTrue(rules.locked(s, at(7)))
    }

    @Test fun `the first day after care asks for one problem`() {
        var s = rules.takeCare(started, day(4), 2)
        assertEquals(1, rules.leftToday(s, at(6)))
        s = s.solve(1, 6)
        assertFalse(rules.locked(s, at(6)))
        assertEquals(3, rules.leftToday(s, at(7)))
    }

    @Test fun `one request covers five days at most and counts once`() {
        val s = rules.takeCare(started, day(4), 50)
        assertEquals(day(8), s.breaks.single().to)
        assertEquals(s, rules.takeCare(s, day(4), 50))
    }

    @Test fun `a request starts on the first day that still needs solving`() {
        assertEquals(day(4), rules.careFrom(started, at(4)))
        assertEquals(day(5), rules.careFrom(started.solve(3, 4), at(4)))
        assertEquals(day(7), rules.careFrom(rules.takeCare(started, day(4), 3), at(5)))
    }

    @Test fun `more days can be asked for only near the end`() {
        val s = rules.takeCare(started, day(4), 5)
        assertFalse(rules.canAskCare(s, at(4)))
        assertTrue(rules.canAskCare(s, at(7)))
        assertTrue(rules.canAskCare(started, at(4)))
    }

    @Test fun `a late yes still saves the streak`() {
        val s = started.solve(3, 1).solve(3, 2)
        assertEquals(0, rules.streak(s, at(6)))
        val cared = rules.takeCare(s, day(3), 3)
        assertEquals(2, rules.streak(cared, at(6)))
        assertEquals(3, rules.streak(cared.solve(1, 6), at(6)))
    }

    @Test fun `a friend sees the days off of the last thirty`() {
        assertEquals(0, rules.careTaken(started, at(4)))
        val s = rules.takeCare(rules.takeCare(started, day(1), 3), day(20), 2)
        assertEquals(5, rules.careTaken(s, at(20)))
        // On the 31st, the 1st is more than 30 days ago.
        assertEquals(4, rules.careTaken(s, at(31)))
    }

    @Test fun `days off nobody agreed to end today but keep the streak`() {
        val s = rules.takeCare(started.solve(3, 1).solve(3, 2), day(3), 5)
        val ended = rules.endFreeCare(s, at(5), alone = false) { false }
        assertTrue(rules.locked(ended, at(5)))
        assertEquals(day(4), ended.breaks.single().to)
        assertEquals(2, rules.streak(ended, at(5)))
        // Asking again covers today.
        assertEquals(day(5), rules.careFrom(ended, at(5)))
        assertFalse(rules.locked(rules.takeCare(ended, day(5), 1), at(5)))
    }

    @Test fun `days off that began today go completely`() =
        assertTrue(rules.endFreeCare(rules.takeCare(started, day(5), 3), at(5), alone = false) { false }.breaks.isEmpty())

    @Test fun `agreed, past and trip days are left alone`() {
        val s = rules.planTrip(rules.takeCare(rules.takeCare(started, day(1), 1), day(4), 3), day(8), day(9), at(4))
        assertEquals(s, rules.endFreeCare(s, at(5), alone = false) { it.from == day(4) })
    }

    @Test fun `without a partner, old days off go on within the limit`() {
        val s = rules.takeCare(started, day(4), 5)
        val kept = rules.endFreeCare(s, at(5), alone = true) { false }
        // The 4th is used, so two of the three are left.
        assertFalse(rules.locked(kept, at(6)))
        assertTrue(rules.locked(kept, at(7)))
    }

    @Test fun `three days alone in any thirty`() {
        var s = rules.takeAlone(started, 2, at(4))
        assertFalse(rules.locked(s, at(5)))
        assertTrue(rules.locked(s, at(6)))
        assertEquals(1, rules.aloneLeft(s, at(6)))
        s = rules.takeAlone(s, 3, at(6))
        assertFalse(rules.locked(s, at(6)))
        assertTrue(rules.locked(s, at(7)))
        assertEquals(s, rules.takeAlone(s, 1, at(7)))
        assertEquals(0, rules.aloneLeft(s, at(31)))
        // Coming back early keeps the rest, and days a partner agreed to count too.
        assertEquals(2, rules.aloneLeft(rules.endBreak(rules.takeAlone(started, 3, at(4)), at(5)), at(5)))
        assertEquals(0, rules.aloneLeft(rules.takeCare(started, day(4), 5), at(9)))
        // After thirty days they come back.
        assertEquals(2, rules.aloneLeft(s, at(4) + 31 * 86400L))
    }

    @Test fun `added days off join the running ones and end with them`() {
        val s = rules.takeAlone(rules.takeAlone(started, 2, at(4)), 1, at(5))
        assertEquals(day(6), s.breaks.single().to)
        assertEquals(s, rules.takeCare(s, day(6), 1))
        val back = rules.endBreak(s, at(5))
        assertTrue(rules.locked(back, at(5)) && rules.locked(back, at(6)))
    }

    @Test fun `days off on a trip are free`() {
        val s = rules.takeCare(rules.planTrip(started, day(5), day(9), at(4)).solve(3, 4), day(6), 3)
        assertEquals(Away.CARE, rules.breakToday(s, at(7))!!.why)
        assertEquals(2, rules.owed(s))
        assertEquals(Away.TRIP, rules.breakToday(s, at(9))!!.why)
    }

    @Test fun `a trip keeps the streak`() {
        val s = rules.planTrip(started.solve(3, 3).solve(3, 4), day(5), day(12), at(4))
        assertEquals(2, rules.streak(s, at(12)))
        assertEquals(2, rules.streak(s, at(13)))
    }

    @Test fun `the finish date steps over breaks`() {
        val s = started.solve(54, 1)
        assertEquals(day(3), rules.finishDay(s, at(2)))
        assertEquals(day(6), rules.finishDay(rules.planTrip(s, day(3), day(5), at(2)), at(2)))
    }

    @Test fun `problems solved on a break still count`() {
        val s = rules.takeCare(started, day(4), 3).solve(3, 5)
        assertTrue(rules.doneToday(s, at(5)))
        assertEquals(1, rules.streak(s, at(6)))
    }
}
