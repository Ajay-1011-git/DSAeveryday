package com.dsaeveryday.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class GoalTest {
    private val today = LocalDate.of(2026, 12, 28)
    private val tomorrow = today.plusDays(1)

    @Test fun `a higher number counts at once`() = assertEquals(4, Goal(3).change(4, today, free = false).on(today))

    @Test fun `a lower number starts the next day`() {
        val g = Goal(3).change(1, today, free = false)
        assertEquals(3, g.on(today))
        assertEquals(1, g.on(tomorrow))
        assertEquals(1, g.on(tomorrow.plusDays(9)))
        assertEquals(1, g.chosen)
    }

    @Test fun `once today is done a lower number counts at once`() = assertEquals(1, Goal(3).change(1, today, free = true).on(today))

    @Test fun `choosing today's number again cancels a waiting one`() =
        assertEquals(Goal(3), Goal(3).change(1, today, free = false).change(3, today, free = false))

    @Test fun `a waiting number can be changed without touching today`() {
        val g = Goal(3).change(1, today, free = false).change(2, today, free = false)
        assertEquals(3, g.on(today))
        assertEquals(2, g.on(tomorrow))
    }

    @Test fun `a second change after the first has started`() {
        val g = Goal(4).change(2, today, free = false).change(1, tomorrow, free = false)
        assertEquals(2, g.on(tomorrow))
        assertEquals(1, g.on(tomorrow.plusDays(1)))
    }
}
