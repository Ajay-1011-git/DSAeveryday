package com.dsaeveryday.app

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

sealed interface Fetched {
    data class Ok(val submissions: List<Submission>) : Fetched
    data object NoSuchUser : Fetched
    data object Failed : Fetched
}

object LeetCode {
    // LeetCode returns at most 20 accepted submissions, newest first.
    private const val QUERY = "query(\$u:String!){matchedUser(username:\$u){username} " +
        "recentAcSubmissionList(username:\$u,limit:20){title titleSlug timestamp}}"

    /** Blocking: call it off the main thread. */
    fun fetch(username: String): Fetched = try {
        val c = URL(BuildConfig.LEETCODE_URL).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Referer", "https://leetcode.com")
            val body = JSONObject().put("query", QUERY).put("variables", JSONObject().put("u", username))
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) Fetched.Failed
            else parse(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        Fetched.Failed
    }

    private fun parse(text: String): Fetched {
        val root = JSONObject(text)
        val data = root.optJSONObject("data") ?: return Fetched.Failed
        if (data.isNull("matchedUser")) {
            val missing = root.optJSONArray("errors")?.toString()?.contains("does not exist") == true
            return if (missing) Fetched.NoSuchUser else Fetched.Failed
        }
        val a = data.optJSONArray("recentAcSubmissionList") ?: return Fetched.Failed
        return Fetched.Ok(List(a.length()) {
            val o = a.getJSONObject(it)
            Submission(o.getString("title"), o.getString("titleSlug"), o.getString("timestamp").toLong())
        })
    }
}

/** Asks LeetCode what was solved and records it. */
object Sync {
    /** A sentence for the user, or null when today is done. */
    fun run(ctx: Context): String? {
        val store = Store.get(ctx)
        if (!store.ready) return "Add your LeetCode username first."
        val name = store.username
        // A friend may have said yes meanwhile.
        Friends.quietly(ctx)
        val message = when (val r = LeetCode.fetch(name)) {
            Fetched.Failed -> if (store.onBreak()) null else "Couldn't reach LeetCode. Check your internet and try again."
            Fetched.NoSuchUser -> "LeetCode has no user called $name."
            is Fetched.Ok -> {
                val now = Store.now()
                val rules = store.rules
                val s = store.update { rules.apply(it, r.submissions, now) }
                if (rules.doneToday(s, now) || rules.breakToday(s, now) != null) null else explain(store, rules, s, r.submissions, now)
            }
        }
        ProgressWidget.refresh(ctx)
        return message
    }

    /** Says why something solved today did not unlock, instead of only "still locked". */
    private fun explain(store: Store, rules: Rules, s: State, subs: List<Submission>, now: Long): String {
        val today = rules.day(now)
        val counted = rules.solvedToday(s, now)
        if (counted > 0) return "$counted counted today. ${rules.leftToday(s, now)} more to go."
        val latest = subs.filter { rules.day(it.time) == today }.maxByOrNull { it.time }
            ?: return "No accepted solution yet today."
        return if (store.problems.none { it.slug == latest.slug }) "${latest.title} isn't in the ${store.list.title}, so it doesn't count."
        else "You've solved ${latest.title} before, and this week's ${Rules.WEEKLY_REDOS} repeats are used."
    }
}
