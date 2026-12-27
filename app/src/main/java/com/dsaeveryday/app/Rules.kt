package com.dsaeveryday.app

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Every decision about locking and unlocking lives here, with no Android code, so it can be unit tested. */

data class Problem(
    val category: String,
    val id: String,
    val title: String,
    val slug: String,
    val difficulty: String,
    val premium: Boolean,
)

/** An accepted LeetCode submission. [time] is in seconds since 1970. */
data class Submission(val title: String, val slug: String, val time: Long)

enum class Kind { NEW, REDO }

/** A submission that counted towards a day's goal. */
data class Credit(val day: LocalDate, val slug: String, val kind: Kind)

data class Config(
    val goal: Int = 1,
    /** The day runs from this hour to the same hour tomorrow, so solving at 1am still counts for the evening before. */
    val dayStartHour: Int = 6,
    val hasPremium: Boolean = false,
    val zone: ZoneId = ZoneId.systemDefault(),
)

data class State(
    /** Slug to the time it was first solved, or ticked by hand. */
    val solved: Map<String, Long> = emptyMap(),
    val credits: List<Credit> = emptyList(),
    val doneDays: Set<LocalDate> = emptySet(),
    /** Newest submission already counted; 0 before the first check. */
    val lastProcessed: Long = 0,
    /** The day each emergency pass was used. */
    val passes: List<LocalDate> = emptyList(),
    val passUntil: Long = 0,
    /** Problems put off for later, oldest skip first. */
    val skipped: List<String> = emptyList(),
)

class Rules(val problems: List<Problem>, val cfg: Config) {
    private val bySlug = problems.associateBy { it.slug }

    fun day(time: Long): LocalDate =
        Instant.ofEpochSecond(time).atZone(cfg.zone).toLocalDateTime().minusHours(cfg.dayStartHour.toLong()).toLocalDate()

    private fun week(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun available() = problems.filter { cfg.hasPremium || !it.premium }

    /** The first unsolved problem in list order. Skipped ones wait until nothing else is left. */
    fun nextProblem(s: State): Problem? {
        val left = available().filter { it.slug !in s.solved }
        return left.firstOrNull { it.slug !in s.skipped } ?: left.minByOrNull { s.skipped.indexOf(it.slug) }
    }

    /** Skipped problems that are still unsolved. */
    fun skipped(s: State) = available().filter { it.slug in s.skipped && it.slug !in s.solved }

    /** Changes only which problem is suggested. Today's goal stays the same, so skipping never unlocks anything. */
    fun skip(s: State): State {
        val slug = nextProblem(s)?.slug ?: return s
        return s.copy(skipped = s.skipped - slug + slug)
    }

    fun canSkip(s: State) = available().count { it.slug !in s.solved } > 1

    /** Counts new submissions. Running it twice on the same list changes nothing. */
    fun apply(start: State, submissions: List<Submission>, now: Long): State {
        var s = start
        val firstCheck = start.lastProcessed == 0L
        val today = day(now)
        for (sub in submissions.sortedBy { it.time }) {
            if (sub.time <= start.lastProcessed) continue
            val d = day(sub.time)
            if (sub.slug !in bySlug) {
                // Not on this list, so it earns nothing, but it is remembered in case the list changes.
                if (sub.slug !in s.solved) s = s.copy(solved = s.solved + (sub.slug to sub.time))
                continue
            }
            if (firstCheck && d < today) {
                // Solved before the app was installed: part of the progress, but earns nothing.
                s = s.copy(solved = s.solved + (sub.slug to sub.time))
                continue
            }
            if (s.credits.any { it.day == d && it.slug == sub.slug }) continue
            val before = s.solved[sub.slug]
            // A tick made by hand on the same day is the same solve, not a repeat.
            val kind = if (before == null || day(before) == d) Kind.NEW else Kind.REDO
            if (kind == Kind.REDO && redosLeft(s, d) == 0) continue
            s = s.copy(
                solved = if (before == null) s.solved + (sub.slug to sub.time) else s.solved,
                credits = s.credits + Credit(d, sub.slug, kind),
            )
            if (s.credits.count { it.day == d } >= cfg.goal) s = s.copy(doneDays = s.doneDays + d)
        }
        // Never 0 after a check, or the next one would be treated as the first again.
        val newest = submissions.maxOfOrNull { it.time } ?: 0
        return s.copy(lastProcessed = maxOf(s.lastProcessed, newest, 1))
    }

    /** Repeats that may still count in [d]'s week. Unlimited once there is nothing new left to solve. */
    fun redosLeft(s: State, d: LocalDate): Int {
        if (nextProblem(s) == null) return Int.MAX_VALUE
        return (WEEKLY_REDOS - s.credits.count { it.kind == Kind.REDO && week(it.day) == week(d) }).coerceAtLeast(0)
    }

    fun solvedToday(s: State, now: Long) = s.credits.count { it.day == day(now) }

    fun doneToday(s: State, now: Long) = day(now) in s.doneDays

    fun leftToday(s: State, now: Long) = if (doneToday(s, now)) 0 else (cfg.goal - solvedToday(s, now)).coerceAtLeast(1)

    fun passActive(s: State, now: Long) = now < s.passUntil

    fun locked(s: State, now: Long) = !doneToday(s, now) && !passActive(s, now)

    fun passesLeft(s: State, now: Long) =
        (WEEKLY_PASSES - s.passes.count { week(it) == week(day(now)) }).coerceAtLeast(0)

    fun usePass(s: State, now: Long): State =
        if (passesLeft(s, now) == 0) s
        else s.copy(passes = s.passes + day(now), passUntil = now + PASS_MINUTES * 60)

    /** Days solved without ever missing two in a row. One missed day does not reset it. */
    fun streak(s: State, now: Long): Int {
        var d = day(now)
        // Today is still open, so it is not a miss yet.
        var misses = if (d in s.doneDays) 0 else -1
        var count = 0
        while (true) {
            if (d in s.doneDays) { count++; misses = 0 } else if (++misses >= 2) return count
            d = d.minusDays(1)
        }
    }

    /** The day the list is finished if the goal is met every day from now on. */
    fun finishDay(s: State, now: Long): LocalDate? {
        val left = available().count { it.slug !in s.solved }
        if (left == 0) return null
        val days = (left + cfg.goal - 1) / cfg.goal
        return day(now).plusDays((if (doneToday(s, now)) days else days - 1).toLong())
    }

    companion object {
        const val WEEKLY_REDOS = 2
        const val WEEKLY_PASSES = 2
        const val PASS_MINUTES = 15L
    }
}
