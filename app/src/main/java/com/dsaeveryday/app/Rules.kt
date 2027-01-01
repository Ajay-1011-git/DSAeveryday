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

/** Problems per day. A lower number can always be chosen, but [later] only takes over on [from], never on an unfinished day. */
data class Goal(val now: Int, val later: Int? = null, val from: LocalDate? = null) {
    fun on(day: LocalDate) = if (later != null && from != null && day >= from) later else now

    /** What the person asked for last, whether or not it has started. */
    val chosen get() = later ?: now

    /** [free] once today is done, when any change may count at once. */
    fun change(to: Int, today: LocalDate, free: Boolean) =
        if (free || to >= on(today)) Goal(to) else Goal(on(today), to, today.plusDays(1))
}

/** Why there is no goal for a while. */
enum class Away { TRIP, CARE }

/**
 * Days without a goal, both ends included. A trip is planned ahead and costs one extra problem per day, solved before
 * or after it; [packed] counts those. Care is a few days off that a friend agreed to, and costs nothing.
 */
data class Break(val from: LocalDate, val to: LocalDate, val why: Away, val packed: Int = 0) {
    operator fun contains(d: LocalDate) = d in from..to
    val days get() = (to.toEpochDay() - from.toEpochDay()).toInt() + 1
}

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
    /** Trips and days off, oldest first. Past ones stay, so the streak can step over them. */
    val breaks: List<Break> = emptyList(),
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
            val count = s.credits.count { it.day == d }
            val trip = trip(s)
            // Anything beyond the usual goal goes towards the trip, and so does everything solved while away.
            if (trip != null && owed(s) > 0 && (count > minOf(cfg.goal, MOST_A_DAY - 1) || d in trip))
                s = s.copy(breaks = s.breaks.map { if (it == trip) it.copy(packed = it.packed + 1) else it })
            if (count >= goalFor(s, d)) s = s.copy(doneDays = s.doneDays + d)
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

    fun leftToday(s: State, now: Long) = if (doneToday(s, now)) 0 else if (breakToday(s, now) != null) 0
        else (goalFor(s, day(now)) - solvedToday(s, now)).coerceAtLeast(1)

    fun passActive(s: State, now: Long) = now < s.passUntil

    fun locked(s: State, now: Long) = !doneToday(s, now) && !passActive(s, now) && breakToday(s, now) == null

    fun passesLeft(s: State, now: Long) =
        (WEEKLY_PASSES - s.passes.count { week(it) == week(day(now)) }).coerceAtLeast(0)

    fun usePass(s: State, now: Long): State =
        if (passesLeft(s, now) == 0) s
        else s.copy(passes = s.passes + day(now), passUntil = now + PASS_MINUTES * 60)

    // Trips and days off

    /** The break covering [d]. Care comes first, so days off during a trip are free: falling ill there is not held against anyone. */
    fun breakOn(s: State, d: LocalDate) = s.breaks.filter { d in it }.maxByOrNull { it.why }

    fun breakToday(s: State, now: Long) = breakOn(s, day(now))

    /** The latest trip: planned, under way, or over. */
    fun trip(s: State) = s.breaks.lastOrNull { it.why == Away.TRIP }

    /** Extra problems the latest trip costs. Days a friend agreed to are free. */
    fun cost(s: State): Int {
        val t = trip(s) ?: return 0
        return (0 until t.days).count { i -> breakOn(s, t.from.plusDays(i.toLong()))?.why == Away.TRIP }
    }

    /** Extra problems the latest trip still needs. */
    fun owed(s: State) = (cost(s) - (trip(s)?.packed ?: 0)).coerceAtLeast(0)

    /** What it takes to finish [d]: one more than usual while catching up, and a single one on the first day after care. */
    fun goalFor(s: State, d: LocalDate): Int {
        val trip = trip(s)
        return when {
            breakOn(s, d) == null && breakOn(s, d.minusDays(1))?.why == Away.CARE -> 1
            trip != null && d > trip.to && owed(s) > 0 -> maxOf(cfg.goal, minOf(cfg.goal + 1, MOST_A_DAY))
            else -> cfg.goal
        }
    }

    /** A new trip can be planned, or a planned one changed, unless one is under way or still to be made up. */
    fun canPlanTrip(s: State, now: Long): Boolean {
        val t = trip(s) ?: return true
        return t.from > day(now) || t.to < day(now) && owed(s) == 0
    }

    /** Starts tomorrow at the earliest, so a trip never opens the apps today. */
    fun planTrip(s: State, from: LocalDate, to: LocalDate, now: Long): State {
        val today = day(now)
        if (!canPlanTrip(s, now) || from <= today || to < from) return s
        val old = trip(s)?.takeIf { it.from > today }
        val new = Break(from, minOf(to, from.plusDays(LONGEST_TRIP - 1)), Away.TRIP)
        return s.copy(breaks = s.breaks - setOfNotNull(old) + new.copy(packed = minOf(old?.packed ?: 0, new.days)))
    }

    /** The first day a new request would cover: today, or the first one that isn't solved or already off. */
    fun careFrom(s: State, now: Long): LocalDate {
        var d = day(now)
        while (d in s.doneDays || breakOn(s, d)?.why == Away.CARE) d = d.plusDays(1)
        return d
    }

    /** More days can be asked for once the ones already agreed to are nearly over. */
    fun canAskCare(s: State, now: Long) = careFrom(s, now) <= day(now).plusDays(2)

    /** Days off someone without a partner can still take: [ALONE] in any 30 days, counting those a partner agreed to. */
    fun aloneLeft(s: State, now: Long) = (ALONE - careTaken(s, now)).coerceAtLeast(0)

    fun takeAlone(s: State, days: Int, now: Long): State =
        minOf(days, aloneLeft(s, now)).let { if (it < 1 || !canAskCare(s, now)) s else takeCare(s, careFrom(s, now), it) }

    /**
     * A friend said yes. Counts from the day it was asked for, so a late answer still saves the streak.
     * Days that follow on from others off join them, so they end together. Safe to call twice.
     */
    fun takeCare(s: State, from: LocalDate, days: Int): State {
        val new = Break(from, from.plusDays(days.coerceIn(1, LONGEST_CARE) - 1L), Away.CARE)
        if ((0L until new.days).all { breakOn(s, from.plusDays(it))?.why == Away.CARE }) return s
        val before = s.breaks.find { it.why == Away.CARE && it.to == from.minusDays(1) }
        return s.copy(breaks = s.breaks - setOfNotNull(before) + new.copy(from = before?.from ?: from))
    }

    /**
     * Up to version 2.1 anyone could give themselves days off. Those stop here, today included, and need a yes to go on.
     * The days before today stay, so nobody's streak breaks. [agreed] tells which ones a partner has said yes to.
     * With no partner to ask ([alone]) they go on, as far as [takeAlone] allows.
     */
    fun endFreeCare(s: State, now: Long, alone: Boolean, agreed: (Break) -> Boolean): State {
        val today = day(now)
        val last = s.breaks.filter { it.why == Away.CARE && it.to >= today && !agreed(it) }.maxOfOrNull { it.to } ?: return s
        val ended = s.copy(breaks = s.breaks.mapNotNull {
            if (it.why != Away.CARE || it.to < today || agreed(it)) it else if (it.from >= today) null else it.copy(to = today.minusDays(1))
        })
        return if (alone) takeAlone(ended, Break(today, last, Away.CARE).days, now) else ended
    }

    /** Days off agreed to in the last 30 days, shown to the friend who decides. */
    fun careTaken(s: State, now: Long): Int {
        val since = day(now).minusDays(29)
        return s.breaks.filter { it.why == Away.CARE }
            .flatMap { b -> (0L until b.days).map(b.from::plusDays) }.distinct().count { it >= since }
    }

    /** Back early: today counts again, and a trip costs only the days that were used. */
    fun endBreak(s: State, now: Long): State {
        val b = breakToday(s, now) ?: return s
        val yesterday = day(now).minusDays(1)
        return s.copy(breaks = s.breaks.mapNotNull { if (it != b) it else if (it.from > yesterday) null else it.copy(to = yesterday) })
    }

    /** Only before it starts. */
    fun cancelTrip(s: State, now: Long): State {
        val t = trip(s)?.takeIf { it.from > day(now) } ?: return s
        return s.copy(breaks = s.breaks - t)
    }

    /** Days solved without ever missing two in a row. One missed day does not reset it, and breaks are stepped over. */
    fun streak(s: State, now: Long): Int {
        var d = day(now)
        // Today is still open, so it is not a miss yet.
        var misses = if (d in s.doneDays) 0 else -1
        var count = 0
        while (true) {
            if (d in s.doneDays) { count++; misses = 0 } else if (breakOn(s, d) == null && ++misses >= 2) return count
            d = d.minusDays(1)
        }
    }

    /** The day the list is finished if the goal is met every day from now on. */
    fun finishDay(s: State, now: Long): LocalDate? {
        val left = available().count { it.slug !in s.solved }
        if (left == 0) return null
        var days = (left + cfg.goal - 1) / cfg.goal
        var d = if (doneToday(s, now)) day(now).plusDays(1) else day(now)
        while (true) {
            if (breakOn(s, d) == null && --days == 0) return d
            d = d.plusDays(1)
        }
    }

    companion object {
        const val WEEKLY_REDOS = 2
        const val WEEKLY_PASSES = 2
        const val PASS_MINUTES = 15L
        /** Catching up never asks for more than this in a day. */
        const val MOST_A_DAY = 4
        const val LONGEST_TRIP = 14L
        /** The most days off one request can ask for. */
        const val LONGEST_CARE = 5
        /** Days off in any 30 that someone without a partner can take without asking anyone. */
        const val ALONE = 3
    }
}
