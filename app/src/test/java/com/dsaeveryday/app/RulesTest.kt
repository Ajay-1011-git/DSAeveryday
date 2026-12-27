package com.dsaeveryday.app

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class RulesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val list = ('a'..'f').map { Problem("Cat", "$it", "$it", "$it", "Easy", premium = it == 'b') }
    private val rules = Rules(list, Config(zone = zone))

    // 2026-12-28 is a Monday.
    private fun at(day: Int, hour: Int, min: Int = 0) =
        LocalDateTime.of(2026, 12, day, hour, min).atZone(zone).toEpochSecond()
    private fun sub(slug: String, t: Long) = Submission(slug, slug, t)
    private val started = State(lastProcessed = 1)

    @Test fun startsLocked() = assertTrue(rules.locked(State(), at(28, 9)))

    @Test fun newProblemUnlocksUntilNextMorning() {
        val s = rules.apply(started, listOf(sub("a", at(28, 10))), at(28, 11))
        assertFalse(rules.locked(s, at(28, 23)))
        assertFalse(rules.locked(s, at(29, 5, 59)))
        assertTrue(rules.locked(s, at(29, 6)))
    }

    @Test fun solvingAfterMidnightCountsForTheEveningBefore() {
        val s = rules.apply(started, listOf(sub("a", at(29, 1))), at(29, 1, 5))
        assertEquals(setOf(LocalDate.of(2026, 12, 28)), s.doneDays)
        assertTrue(rules.locked(s, at(29, 6)))
    }

    @Test fun problemOutsideTheListDoesNotUnlock() =
        assertTrue(rules.locked(rules.apply(started, listOf(sub("zzz", at(28, 10))), at(28, 11)), at(28, 11)))

    @Test fun firstCheckImportsOldSolvesWithoutUnlocking() {
        val s = rules.apply(State(), listOf(sub("a", at(20, 10))), at(28, 9))
        assertTrue("a" in s.solved)
        assertTrue(rules.locked(s, at(28, 9)))
        assertTrue(s.credits.isEmpty())
    }

    @Test fun emptyFirstCheckIsRememberedAsAFirstCheck() {
        val s = rules.apply(State(), emptyList(), at(27, 9))
        val later = rules.apply(s, listOf(sub("a", at(27, 12))), at(28, 9))
        assertTrue(LocalDate.of(2026, 12, 27) in later.doneDays)
    }

    @Test fun checkingTwiceChangesNothing() {
        val subs = listOf(sub("a", at(28, 10)))
        val once = rules.apply(started, subs, at(28, 11))
        assertEquals(once, rules.apply(once, subs, at(28, 12)))
    }

    @Test fun resubmittingTheSameDayCountsOnce() {
        val two = Rules(list, Config(goal = 2, zone = zone))
        val s = two.apply(started, listOf(sub("a", at(28, 10)), sub("a", at(28, 11))), at(28, 12))
        assertEquals(1, two.leftToday(s, at(28, 12)))
        assertTrue(two.locked(s, at(28, 12)))
    }

    @Test fun onlyTwoRepeatsCountPerWeek() {
        var s = started.copy(solved = mapOf("a" to at(1, 10)))
        for (d in 28..30) s = rules.apply(s, listOf(sub("a", at(d, 10))), at(d, 11))
        assertFalse(LocalDate.of(2026, 12, 30) in s.doneDays)
        assertEquals(2, s.doneDays.size)
        assertEquals(0, rules.redosLeft(s, LocalDate.of(2026, 12, 30)))
        assertEquals(2, rules.redosLeft(s, LocalDate.of(2027, 1, 4)))
    }

    @Test fun tickingByHandNeverUnlocksButTheRealSolveStillCountsAsNew() {
        val ticked = started.copy(solved = mapOf("a" to at(28, 9)))
        assertTrue(rules.locked(ticked, at(28, 9)))
        val s = rules.apply(ticked, listOf(sub("a", at(28, 10))), at(28, 11))
        assertEquals(Kind.NEW, s.credits.single().kind)
    }

    @Test fun passUnlocksForFifteenMinutesTwiceAWeek() {
        var s = rules.usePass(started, at(28, 10))
        assertFalse(rules.locked(s, at(28, 10, 14)))
        assertTrue(rules.locked(s, at(28, 10, 15)))
        s = rules.usePass(s, at(29, 10))
        assertEquals(0, rules.passesLeft(s, at(30, 10)))
        assertEquals(s, rules.usePass(s, at(30, 10)))
        assertEquals(2, rules.passesLeft(s, at(28, 10) + 7 * 86400))
    }

    @Test fun premiumProblemsAreNotSuggested() {
        val s = started.copy(solved = mapOf("a" to 1L))
        assertEquals("c", rules.nextProblem(s)?.slug)
        assertEquals("b", Rules(list, Config(hasPremium = true, zone = zone)).nextProblem(s)?.slug)
    }

    @Test fun skippingSuggestsTheNextProblemButStaysLocked() {
        val s = rules.skip(started)
        assertEquals("c", rules.nextProblem(s)?.slug)
        assertTrue(rules.locked(s, at(28, 10)))
        assertEquals(1, rules.leftToday(s, at(28, 10)))
    }

    @Test fun skippedProblemsComeBackInOrderWhenNothingElseIsLeft() {
        var s = started.copy(solved = mapOf("d" to 1L, "e" to 1L, "f" to 1L))
        s = rules.skip(rules.skip(s))
        assertEquals("a", rules.nextProblem(s)?.slug)
        // Skipping again moves on to the other one instead of getting stuck.
        assertEquals("c", rules.nextProblem(rules.skip(s))?.slug)
    }

    @Test fun aSkippedProblemStillCountsWhenSolved() {
        val s = rules.apply(rules.skip(started), listOf(sub("a", at(28, 10))), at(28, 11))
        assertFalse(rules.locked(s, at(28, 11)))
        assertEquals(Kind.NEW, s.credits.single().kind)
        assertTrue(rules.skipped(s).isEmpty())
    }

    @Test fun theLastProblemCannotBeSkipped() {
        assertTrue(rules.canSkip(started))
        assertFalse(rules.canSkip(started.copy(solved = listOf("a", "c", "d", "e").associateWith { 1L })))
    }

    @Test fun goalOfFourNeedsFourAndExtrasStillCount() {
        val four = Rules(list, Config(goal = 4, zone = zone))
        val slugs = list.filter { !it.premium }.map { it.slug }
        var s = State(lastProcessed = 1)
        slugs.take(3).forEachIndexed { i, slug -> s = four.apply(s, listOf(Submission(slug, slug, at(28, 9 + i))), at(28, 9 + i)) }
        assertTrue(four.locked(s, at(28, 12)))
        assertEquals(1, four.leftToday(s, at(28, 12)))
        s = four.apply(s, listOf(Submission(slugs[3], slugs[3], at(28, 13))), at(28, 13))
        assertFalse(four.locked(s, at(28, 13)))
        s = four.apply(s, listOf(Submission(slugs[4], slugs[4], at(28, 14))), at(28, 14))
        assertEquals(5, s.solved.size)
        assertFalse(four.locked(s, at(28, 14)))
        assertTrue(four.locked(s, at(29, 6)))
    }

    @Test fun repeatsAreUnlimitedWhenNothingNewIsLeft() {
        var s = started.copy(solved = rules.available().associate { it.slug to 1L })
        for (d in 28..31) s = rules.apply(s, listOf(sub("a", at(d, 10))), at(d, 11))
        assertEquals(4, s.doneDays.size)
    }

    @Test fun streakSurvivesOneMissButNotTwo() {
        fun days(vararg d: Int) = started.copy(doneDays = d.map { LocalDate.of(2026, 12, it) }.toSet())
        assertEquals(0, rules.streak(started, at(28, 10)))
        assertEquals(3, rules.streak(days(25, 26, 28), at(28, 10)))
        assertEquals(2, rules.streak(days(26, 27), at(28, 10)))
        assertEquals(1, rules.streak(days(26), at(28, 10)))
        assertEquals(0, rules.streak(days(25), at(28, 10)))
        assertEquals(1, rules.streak(days(24, 25, 28), at(28, 10)))
    }

    @Test fun finishDayAssumesTheGoalIsMetDaily() {
        // Five problems without Premium, starting today.
        assertEquals(LocalDate.of(2027, 1, 1), rules.finishDay(started, at(28, 10)))
        val s = rules.apply(started, listOf(sub("a", at(28, 10))), at(28, 11))
        assertEquals(LocalDate.of(2027, 1, 1), rules.finishDay(s, at(28, 11)))
    }

    @Test fun raisingTheGoalAfterFinishingDoesNotRelockToday() {
        val s = rules.apply(started, listOf(sub("a", at(28, 10))), at(28, 11))
        assertFalse(Rules(list, Config(goal = 3, zone = zone)).locked(s, at(28, 12)))
    }

    @Test fun solvesFromAnotherListAreKeptForLater() {
        val other = Rules(list + Problem("Cat", "z", "z", "z", "Easy", premium = false), Config(zone = zone))
        val s = rules.apply(started, listOf(sub("z", at(27, 10))), at(28, 9))
        assertEquals(0, s.credits.size)
        assertTrue("z" in s.solved)
        // After switching lists it is already ticked, and recent solutions are looked at again without earning yesterday's.
        val after = other.apply(s.copy(lastProcessed = 0), listOf(sub("z", at(27, 10))), at(28, 9))
        assertTrue(other.locked(after, at(28, 9)))
        assertEquals("a", other.nextProblem(after)?.slug)
    }

    @Test fun switchingListsCountsTodaysSolveOnce() {
        val s = rules.apply(started, listOf(sub("a", at(28, 10))), at(28, 11))
        val again = rules.apply(s.copy(lastProcessed = 0), listOf(sub("a", at(28, 10))), at(28, 12))
        assertEquals(1, again.credits.size)
        assertFalse(rules.locked(again, at(28, 12)))
    }
}
