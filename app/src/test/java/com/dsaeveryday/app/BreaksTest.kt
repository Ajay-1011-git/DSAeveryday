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

    @Test fun `care starts at once and costs nothing`() {
        val s = rules.takeCare(started, 3, at(4))
        assertFalse(rules.locked(s, at(4)))
        assertFalse(rules.locked(s, at(6)))
        assertEquals(0, rules.leftToday(s, at(5)))
        assertEquals(0, rules.owed(s))
        assertTrue(rules.locked(s, at(7)))
    }

    @Test fun `the first day after care asks for one problem`() {
        var s = rules.takeCare(started, 2, at(4))
        assertEquals(1, rules.leftToday(s, at(6)))
        s = s.solve(1, 6)
        assertFalse(rules.locked(s, at(6)))
        assertEquals(3, rules.leftToday(s, at(7)))
    }

    @Test fun `care can be extended again and again`() {
        var s = rules.takeCare(started, 3, at(4))
        s = rules.takeCare(s, 3, at(6))
        assertEquals(day(9), s.breaks.single().to)
        s = rules.takeCare(s, 5, at(6))
        assertEquals(day(12), s.breaks.single().to)
        s = rules.takeCare(s, 5, at(12))
        assertEquals(day(17), s.breaks.single().to)
    }

    @Test fun `care covers the days just missed and keeps the streak`() {
        val s = started.solve(3, 1).solve(3, 2)
        assertEquals(0, rules.streak(s, at(6)))
        val cared = rules.takeCare(s, 3, at(6))
        assertEquals(day(3), cared.breaks.single().from)
        assertEquals(2, rules.streak(cared, at(6)))
        assertEquals(2, rules.streak(cared, at(9)))
        assertEquals(3, rules.streak(cared.solve(1, 9), at(9)))
    }

    @Test fun `falling ill on a trip makes those days free`() {
        val s = rules.takeCare(rules.planTrip(started, day(5), day(9), at(4)).solve(3, 4), 3, at(6))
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
        val s = rules.takeCare(started, 3, at(4)).solve(3, 5)
        assertTrue(rules.doneToday(s, at(5)))
        assertEquals(1, rules.streak(s, at(6)))
    }
}
