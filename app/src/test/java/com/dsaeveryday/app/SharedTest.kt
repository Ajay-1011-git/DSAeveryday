package com.dsaeveryday.app

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** The same cases as the browser's share.test.mjs. */
class SharedTest {
    private fun day(d: Int) = LocalDate.of(2027, 1, d)
    private val trip = Break(day(5), day(7), Away.TRIP)
    private val base = Shared(
        State(mapOf("a" to 10, "b" to 20), listOf(Credit(day(1), "a", Kind.NEW)), setOf(day(1)), 20, listOf(day(1)), 0, listOf("c"), listOf(trip)),
        "asha", "NEETCODE_150", Goal(3), 6, false, "Asha", "ABCDEFGH", null, null, null, "p1", true,
    )
    private fun Shared.with(f: State.() -> State) = copy(state = state.f())
    private fun both(theirs: Shared, ours: Shared) = Shared.merge(theirs, ours, base)

    @Test fun `nothing new changes nothing`() = assertEquals(base, both(base, base))

    @Test fun `a change on one side reaches the other`() {
        val new = base.with { copy(solved = solved + ("d" to 30), passUntil = 99, breaks = breaks + Break(day(2), day(3), Away.CARE)) }.copy(goal = Goal(4), username = "bala")
        assertEquals(new, both(new, base))
        assertEquals(new, both(base, new))
    }

    @Test fun `solutions found on both sides count once`() {
        val c = Credit(day(2), "d", Kind.NEW)
        val theirs = base.with { copy(solved = solved + ("d" to 30), credits = credits + c, doneDays = doneDays + day(2), lastProcessed = 30, breaks = listOf(trip.copy(packed = 1))) }
        val ours = theirs.with { copy(solved = solved + ("e" to 40), credits = credits + Credit(day(2), "e", Kind.NEW), lastProcessed = 40, breaks = listOf(trip.copy(packed = 2))) }
        assertEquals(ours, both(theirs, ours))
        assertEquals(ours, both(ours, theirs))
    }

    @Test fun `passes used on both sides both count`() =
        assertEquals(3, both(base.with { copy(passes = passes + day(1)) }, base.with { copy(passes = passes + day(1)) }).state.passes.size)

    @Test fun `different settings changed on each side are both kept`() {
        val m = both(base.copy(goal = Goal(2)), base.copy(premium = true))
        assertEquals(Goal(2), m.goal)
        assertTrue(m.premium)
    }

    @Test fun `a cancelled trip stays cancelled and a shortened one short`() {
        assertTrue(both(base, base.with { copy(breaks = emptyList()) }).state.breaks.isEmpty())
        val short = trip.copy(to = day(6), packed = 1)
        assertEquals(listOf(short), both(base, base.with { copy(breaks = listOf(short)) }).state.breaks)
        assertEquals(listOf(short), both(base.with { copy(breaks = listOf(short)) }, base).state.breaks)
    }

    @Test fun `days off approved on one side survive a trip planned on the other`() {
        val care = Break(day(2), day(4), Away.CARE)
        val m = both(base.with { copy(breaks = breaks + care) }, base.with { copy(breaks = listOf(trip.copy(to = day(9)))) })
        assertEquals(setOf(care, trip.copy(to = day(9))), m.state.breaks.toSet())
    }

    @Test fun `a tick taken away by hand stays away`() =
        assertEquals(setOf("a", "d"), both(base.with { copy(solved = solved + ("d" to 30)) }, base.with { copy(solved = solved - "b") }).state.solved.keys)

    @Test fun `an answered request is gone on both sides`() {
        val ask = Ask("p1", "Priya", 3, day(2))
        val waiting = base.copy(mine = ask)
        assertNull(Shared.merge(waiting.copy(mine = null), waiting, waiting).mine)
        assertEquals(ask, both(base, waiting).mine)
    }
}
