package com.dsaeveryday.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Everything the phone and a linked browser have in common. Blocked apps and sites aren't part of it. */
data class Shared(
    val state: State,
    val username: String,
    val list: String,
    val goal: Goal,
    val dayStart: Int,
    val premium: Boolean,
    val friendName: String,
    val friendCode: String,
    /** Your own request for days off, and the last no. */
    val mine: Ask?,
    val refusedBy: String?,
    val refusedOn: LocalDate?,
    val firstPartner: String?,
    /** Set by the browser once it has used the code. */
    val browser: Boolean,
) {
    fun write(): String = JSONObject().put("v", 1)
        .put("state", write(state))
        .put("username", username).put("list", list)
        .put("goal", goal.now).put("goalLater", goal.later ?: 0).put("goalFrom", goal.from?.toString() ?: "")
        .put("dayStart", dayStart).put("premium", premium)
        .put("friendName", friendName).put("friendCode", friendCode)
        .put("mine", mine?.let { JSONArray(listOf(it.id, it.name, it.days, it.from.toString(), it.taken)) })
        .put("refusedBy", refusedBy ?: "").put("refusedOn", refusedOn?.toString() ?: "")
        .put("firstPartner", firstPartner ?: "").put("browser", browser).toString()

    companion object {
        fun read(json: String): Shared {
            val o = JSONObject(json)
            fun text(k: String) = o.optString(k).ifEmpty { null }
            return Shared(
                readState(o.getJSONObject("state")), o.getString("username"), o.getString("list"),
                Goal(o.getInt("goal"), o.optInt("goalLater").takeIf { it > 0 }, text("goalFrom")?.let(LocalDate::parse)),
                o.getInt("dayStart"), o.getBoolean("premium"), o.getString("friendName"), o.getString("friendCode"),
                o.optJSONArray("mine")?.let { Ask(it.getString(0), it.getString(1), it.getInt(2), LocalDate.parse(it.getString(3)), it.getInt(4)) },
                text("refusedBy"), text("refusedOn")?.let(LocalDate::parse), text("firstPartner"), o.optBoolean("browser"),
            )
        }

        fun write(s: State): JSONObject = JSONObject()
            .put("solved", JSONObject(s.solved))
            .put("credits", JSONArray(s.credits.map { JSONArray(listOf(it.day.toString(), it.slug, it.kind.name)) }))
            .put("doneDays", JSONArray(s.doneDays.map { it.toString() }))
            .put("lastProcessed", s.lastProcessed)
            .put("passes", JSONArray(s.passes.map { it.toString() }))
            .put("passUntil", s.passUntil)
            .put("skipped", JSONArray(s.skipped))
            .put("breaks", JSONArray(s.breaks.map { JSONArray(listOf(it.from.toString(), it.to.toString(), it.why.name, it.packed)) }))

        fun readState(j: JSONObject): State {
            val solved = j.getJSONObject("solved")
            fun <T> each(k: String, make: (JSONArray, Int) -> T) = j.optJSONArray(k)?.let { a -> List(a.length()) { make(a, it) } } ?: emptyList()
            return State(
                solved = solved.keys().asSequence().associateWith { solved.getLong(it) },
                credits = each("credits") { a, i -> a.getJSONArray(i).run { Credit(LocalDate.parse(getString(0)), getString(1), Kind.valueOf(getString(2))) } },
                doneDays = each("doneDays") { a, i -> LocalDate.parse(a.getString(i)) }.toSet(),
                lastProcessed = j.getLong("lastProcessed"),
                passes = each("passes") { a, i -> LocalDate.parse(a.getString(i)) },
                passUntil = j.getLong("passUntil"),
                // Missing in data saved by version 1.3 and older.
                skipped = each("skipped") { a, i -> a.getString(i) },
                // Missing in data saved by version 1.8 and older.
                breaks = each("breaks") { a, i -> a.getJSONArray(i).run { Break(LocalDate.parse(getString(0)), LocalDate.parse(getString(1)), Away.valueOf(getString(2)), getInt(3)) } },
            )
        }

        /**
         * Brings together what the other side saved ([theirs]) and what changed here ([ours]) since both were the same
         * ([base]). The browser does exactly this too, in share.js.
         */
        fun merge(theirs: Shared, ours: Shared, base: Shared): Shared {
            fun <T> pick(of: (Shared) -> T): T = if (of(ours) != of(base)) of(ours) else of(theirs)
            return Shared(
                merge(theirs.state, ours.state, base.state),
                pick { it.username }, pick { it.list }, pick { it.goal }, pick { it.dayStart }, pick { it.premium },
                pick { it.friendName }, pick { it.friendCode }, pick { it.mine }, pick { it.refusedBy }, pick { it.refusedOn }, pick { it.firstPartner }, pick { it.browser },
            )
        }

        private fun merge(theirs: State, ours: State, base: State): State {
            val known = base.passes.toMutableList()
            val credited = theirs.credits.map { it.day to it.slug }.toSet()
            fun key(b: Break) = Triple(b.from, b.to, b.why)
            val before = base.breaks.map(::key).toSet()
            val now = ours.breaks.associateBy(::key)
            val kept = theirs.breaks.filter { key(it) in now || key(it) !in before }
                // Both sides see the same solutions, so the higher count is right and adding them up would be wrong.
                .map { it.copy(packed = maxOf(it.packed, now[key(it)]?.packed ?: 0)) }
            val there = kept.map(::key).toSet()
            return State(
                solved = (theirs.solved - (base.solved.keys - ours.solved.keys)).toMutableMap().also { all ->
                    ours.solved.forEach { (slug, t) -> if (slug !in base.solved) all[slug] = minOf(t, all[slug] ?: t) }
                },
                credits = theirs.credits + ours.credits.filter { it !in base.credits && (it.day to it.slug) !in credited },
                doneDays = theirs.doneDays + (ours.doneDays - base.doneDays),
                lastProcessed = maxOf(theirs.lastProcessed, ours.lastProcessed),
                // Two can be used on the same day, so each one is counted.
                passes = theirs.passes + ours.passes.filter { !known.remove(it) },
                passUntil = maxOf(theirs.passUntil, ours.passUntil),
                skipped = if (ours.skipped != base.skipped) ours.skipped else theirs.skipped,
                breaks = kept + ours.breaks.filter { key(it) !in before && key(it) !in there },
            )
        }
    }
}
