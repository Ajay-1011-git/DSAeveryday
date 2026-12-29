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

    private fun Circle.ask(d: Int, first: String? = null) = askable(day(d), first, dayOf)

    @Test fun `the first partner can approve at once`() = assertEquals(rahul, Circle(listOf(rahul)).ask(4, first = "r"))

    @Test fun `a later partner can't approve until the next day`() {
        val c = Circle(listOf(rahul))
        assertNull(c.ask(4, first = "p"))
        assertEquals(rahul, c.ask(5, first = "p"))
    }

    @Test fun `with several friends from an older version nobody can approve until one is chosen`() {
        val c = Circle(listOf(priya, rahul))
        assertTrue(c.mustChoose)
        assertNull(c.partner)
        assertNull(c.ask(9))
    }

    @Test fun `only an accepted partner can approve`() {
        val c = Circle(listOf(priya.copy(bond = Bond.SENT), rahul.copy(bond = Bond.GOT)))
        assertNull(c.ask(9))
        assertEquals("Priya", c.sent!!.name)
        assertEquals(1, c.waiting)
    }

    @Test fun `after a no only the same partner can be asked that day`() {
        val c = Circle(listOf(priya), refusedBy = "p", refusedOn = day(6))
        assertEquals(priya, c.ask(6))
        assertNull(c.copy(friends = listOf(rahul)).ask(6, first = "r"))
        assertEquals(rahul, c.copy(friends = listOf(rahul)).ask(7))
    }

    @Test fun `losing a partner is news`() =
        assertEquals(listOf(News.Left("Priya")), Circle(listOf(priya)).news(Circle()))

    @Test fun `news is told once`() {
        val before = Circle(listOf(priya.copy(bond = Bond.SENT)))
        val after = Circle(listOf(priya, rahul.copy(bond = Bond.GOT)), listOf(ask))
        assertEquals(listOf(News.Wants(ask), News.Knocks("Rahul"), News.Accepted("Priya")), before.news(after))
        assertTrue(after.news(after).isEmpty())
    }

    @Test fun `a request covers its last day`() = assertEquals(day(7), ask.to)
}
