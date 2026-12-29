package com.dsaeveryday.app

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CircleTest {
    private fun day(d: Int) = LocalDate.of(2027, 1, d)
    /** Here a friend's [Friend.since] is simply the day of the month. */
    private val dayOf = { since: Long -> day(since.toInt()) }
    private val priya = Friend("p", "Priya", Bond.FRIENDS, 3)
    private val rahul = Friend("r", "Rahul", Bond.FRIENDS, 4)
    private val ask = Ask("p", "Priya", 3, day(5))

    @Test fun `a new friend can't approve until the next day`() {
        val c = Circle(listOf(priya, rahul))
        assertEquals(listOf(priya), c.askable(day(4), dayOf))
        assertEquals(listOf(priya, rahul), c.askable(day(5), dayOf))
    }

    @Test fun `only accepted friends can approve`() {
        val c = Circle(listOf(priya.copy(bond = Bond.SENT), rahul.copy(bond = Bond.GOT)))
        assertTrue(c.askable(day(9), dayOf).isEmpty())
        assertEquals(1, c.waiting)
    }

    @Test fun `after a no only the same friend can be asked that day`() {
        val c = Circle(listOf(priya, rahul), refusedBy = "p", refusedOn = day(6))
        assertEquals(listOf(priya), c.askable(day(6), dayOf))
        assertEquals(listOf(priya, rahul), c.askable(day(7), dayOf))
    }

    @Test fun `removing the friend who said no doesn't open the others`() =
        assertTrue(Circle(listOf(rahul), refusedBy = "p", refusedOn = day(6)).askable(day(6), dayOf).isEmpty())

    @Test fun `news is told once`() {
        val before = Circle(listOf(priya.copy(bond = Bond.SENT)))
        val after = Circle(listOf(priya, rahul.copy(bond = Bond.GOT)), listOf(ask))
        assertEquals(listOf(News.Wants(ask), News.Knocks("Rahul"), News.Accepted("Priya")), before.news(after))
        assertTrue(after.news(after).isEmpty())
    }

    @Test fun `a request covers its last day`() = assertEquals(day(7), ask.to)
}
