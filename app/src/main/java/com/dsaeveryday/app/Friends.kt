package com.dsaeveryday.app

import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** SENT waits for them, GOT waits for you. */
enum class Bond { SENT, GOT, FRIENDS }

/** [since] is in milliseconds: when it was sent, or accepted once you're friends. */
data class Friend(val id: String, val name: String, val bond: Bond, val since: Long)

/** Days off someone asks a friend for. [id] and [name] are the other person's, whichever side this phone is on. */
data class Ask(val id: String, val name: String, val days: Int, val from: LocalDate, val taken: Int = 0) {
    val to: LocalDate get() = from.plusDays(days - 1L)
}

/** Everything about friends that this phone knows. */
data class Circle(
    val friends: List<Friend> = emptyList(),
    /** Waiting for an answer from you. */
    val asks: List<Ask> = emptyList(),
    /** Your own request, until it's answered. */
    val mine: Ask? = null,
    /** Who said no last, and on which day. */
    val refusedBy: String? = null,
    val refusedOn: LocalDate? = null,
) {
    val real get() = friends.filter { it.bond == Bond.FRIENDS }
    val requests get() = friends.filter { it.bond == Bond.GOT }
    /** Things only you can answer. */
    val waiting get() = asks.size + requests.size

    /**
     * Who may be asked today. A new friend can't approve until the next day, so nobody is added just to say yes, and
     * after a no only the same friend can change it that day, so nobody goes round until someone agrees.
     */
    fun askable(today: LocalDate, dayOf: (Long) -> LocalDate) =
        real.filter { dayOf(it.since) < today && (refusedOn != today || it.id == refusedBy) }

    /** What to tell about when [new] replaces this. */
    fun news(new: Circle): List<News> =
        new.asks.filter { a -> asks.none { it.id == a.id && it.from == a.from && it.days == a.days } }.map(News::Wants) +
            new.requests.filter { r -> friends.none { it.id == r.id } }.map { News.Knocks(it.name) } +
            new.real.filter { r -> friends.any { it.id == r.id && it.bond == Bond.SENT } }.map { News.Accepted(it.name) }
}

sealed interface News {
    data class Wants(val ask: Ask) : News
    data class Knocks(val name: String) : News
    data class Accepted(val name: String) : News
    data class Answered(val ask: Ask, val yes: Boolean) : News
}

/** Friends who approve each other's days off. */
object Friends {
    const val CHANNEL = "friends"
    const val LONGEST_NAME = 24
    /** No letters or digits that look alike. */
    private const val LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val APK = "https://github.com/Ajay-1011-git/DSAeveryday/raw/main/DSA-Everyday.apk"
    private val NOW = JSONObject().put(".sv", "timestamp")

    fun cleanCode(typed: String) = typed.uppercase().filter { it in LETTERS }
    fun showCode(code: String) = code.chunked(4).joinToString("-")

    /** A sentence to show, for a call that failed. */
    class Problem(message: String) : Exception(message)

    // Joining and leaving

    fun join(ctx: Context, name: String) {
        val store = Store.get(ctx)
        val me = store.account ?: Cloud.signUp().also { store.account = it }
        for (attempt in 1..5) {
            val code = List(8) { LETTERS[random.nextInt(LETTERS.length)] }.joinToString("")
            try {
                Cloud.put(me, "codes/$code", JSONObject.quote(me.id))
            } catch (e: Cloud.Refused) {
                // Someone already has this one.
                if (attempt < 5 && (e.code == 401 || e.code == 403)) continue
                throw e
            }
            store.friendName = name
            store.friendCode = code
            return
        }
    }
    private val random = java.security.SecureRandom()

    /** Removes everything of yours that is online. */
    fun leave(ctx: Context) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        sync(ctx)
        val c = store.circle
        Cloud.change(me, mapOf("codes/${store.friendCode}" to null) + c.friends.flatMap { gone(me, it.id) })
        Cloud.delete(me)
        forget(store)
    }

    private fun forget(store: Store) {
        store.account = null
        store.friendCode = ""
        store.changeCircle { Circle() }
    }

    // Friend requests

    fun add(ctx: Context, typed: String) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        val code = cleanCode(typed)
        if (code.length != 8) throw Problem("A friend code has 8 letters and numbers.")
        if (code == store.friendCode) throw Problem("That's your own code. Enter your friend's.")
        val them = Cloud.get(me, "codes/$code").trim('"')
        if (them == "null") throw Problem("Nobody has the code ${showCode(code)}. Check it with your friend.")
        sync(ctx)
        when (store.circle.friends.firstOrNull { it.id == them }?.bond) {
            Bond.FRIENDS -> throw Problem("You're already friends.")
            Bond.SENT -> throw Problem("You've already asked. They still have to accept.")
            Bond.GOT -> return accept(ctx, them)
            null -> {}
        }
        Cloud.change(me, mapOf("box/${me.id}/$them" to box(showCode(code), "sent"), "box/$them/${me.id}" to box(store.friendName, "got")))
        sync(ctx)
    }

    fun accept(ctx: Context, id: String) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        val name = store.circle.friends.firstOrNull { it.id == id }?.name ?: return
        Cloud.change(me, mapOf("box/${me.id}/$id" to box(name, "friends"), "box/$id/${me.id}" to box(store.friendName, "friends")))
        settled(ctx, name)
        sync(ctx)
    }

    /** A request answered in the app needs no notification any more. */
    private fun settled(ctx: Context, name: String) = ctx.getSystemService(NotificationManager::class.java).cancel(knock(name), OTHER)
    private fun knock(name: String) = "$name wants to be your friend"

    private fun box(name: String, state: String) = JSONObject().put("name", name).put("state", state).put("since", NOW)

    /** Ends a friendship, or turns down or takes back a request. */
    fun remove(ctx: Context, id: String) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        Cloud.change(me, gone(me, id).toMap())
        store.circle.friends.firstOrNull { it.id == id }?.let { settled(ctx, it.name) }
        sync(ctx)
    }

    private fun gone(me: Cloud.Account, id: String) =
        listOf("box/${me.id}/$id", "box/$id/${me.id}", "asks/${me.id}/$id", "asks/$id/${me.id}").map { it to null }

    // Days off

    fun ask(ctx: Context, friend: Friend, days: Int) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        val rules = store.rules
        val s = store.state()
        val now = Store.now()
        val ask = Ask(friend.id, friend.name, days, rules.careFrom(s, now), rules.careTaken(s, now))
        Cloud.put(me, "asks/${friend.id}/${me.id}", JSONObject().put("name", store.friendName).put("days", days)
            .put("from", ask.from.toString()).put("taken", ask.taken).put("at", NOW).toString())
        store.changeCircle { it.copy(mine = ask) }
    }

    fun cancel(ctx: Context) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        // They may have answered a moment ago, and a yes shouldn't be thrown away.
        sync(ctx)
        val ask = store.circle.mine ?: return
        Cloud.put(me, "asks/${ask.id}/${me.id}", "null")
        store.changeCircle { it.copy(mine = null) }
    }

    fun answer(ctx: Context, ask: Ask, yes: Boolean) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        try {
            Cloud.put(me, "asks/${me.id}/${ask.id}/answer", if (yes) "\"yes\"" else "\"no\"")
        } catch (e: Cloud.Refused) {
            sync(ctx)
            throw Problem("${ask.name} has taken this request back.")
        }
        store.changeCircle { c -> c.copy(asks = c.asks.filter { it.id != ask.id }) }
        ctx.getSystemService(NotificationManager::class.java).cancel(ask.id, WANTS)
    }

    // Staying up to date

    private val busy = AtomicBoolean()
    private var polledAt = 0L

    /** Called again and again while the screen is on. Looks every two minutes, and more often while you wait for an answer. */
    fun poll(ctx: Context, now: Long) {
        if (now - polledAt < 20_000 && polledAt != 0L) return
        val store = Store.get(ctx)
        if (store.friendCode.isEmpty() || now - polledAt < 120_000 && polledAt != 0L && store.circle.mine == null) return
        polledAt = now
        if (busy.compareAndSet(false, true)) thread { try { quietly(ctx) } finally { busy.set(false) } }
    }

    /** For callers that have something better to do than report a lost connection. */
    fun quietly(ctx: Context) { runCatching { sync(ctx) } }

    @Synchronized
    fun sync(ctx: Context) {
        val store = Store.get(ctx)
        if (!Cloud.on || store.friendCode.isEmpty()) return
        val me = store.account ?: return
        val old = store.circle
        val friends: List<Friend>
        val asks: List<Ask>
        val answer: String?
        try {
            friends = each(Cloud.get(me, "box/${me.id}")) { id, o ->
                Friend(id, o.getString("name"), Bond.valueOf(o.getString("state").uppercase()), o.getLong("since"))
            }
            asks = each(Cloud.get(me, "asks/${me.id}")) { id, o ->
                if (o.has("answer")) null else Ask(id, o.getString("name"), o.getInt("days"), LocalDate.parse(o.getString("from")), o.getInt("taken"))
            }.filter { a -> friends.any { it.id == a.id && it.bond == Bond.FRIENDS } }
            answer = old.mine?.let { Cloud.get(me, "asks/${it.id}/${me.id}") }
        } catch (e: Cloud.Refused) {
            // The account was removed on the server. Starting over is the only way on.
            if (listOf("USER_NOT_FOUND", "USER_DISABLED", "INVALID_REFRESH_TOKEN", "TOKEN_EXPIRED").any { it in e.why }) forget(store)
            throw e
        }
        val news = mutableListOf<News>()
        var fresh = old.copy(friends = friends, asks = asks)
        news += old.news(fresh)
        val mine = old.mine
        if (mine != null && answer != null) when (val reply = if (answer.trim() == "null") "gone" else JSONObject(answer).optString("answer")) {
            "" -> {}
            else -> {
                fresh = fresh.copy(mine = null)
                if (reply == "yes") store.update { store.rules.takeCare(it, mine.from, mine.days) }
                if (reply == "no") fresh = fresh.copy(refusedBy = mine.id, refusedOn = store.rules.day(Store.now()))
                if (reply != "gone") news += News.Answered(mine, reply == "yes")
            }
        }
        // Saved before it is cleared online, so an answer can't get lost in between.
        store.changeCircle { if (it.mine == mine) fresh else fresh.copy(mine = it.mine) }
        if (mine != null && fresh.mine == null) runCatching { Cloud.put(me, "asks/${mine.id}/${me.id}", "null") }
        if (news.any { it is News.Answered && it.yes }) ProgressWidget.refresh(ctx)
        news.forEach { tell(ctx, it) }
    }

    private fun <T : Any> each(json: String, make: (String, JSONObject) -> T?): List<T> {
        if (json.trim() == "null") return emptyList()
        val o = JSONObject(json)
        // One entry that can't be read must not hide the others.
        return o.keys().asSequence().toList().sorted().mapNotNull { k -> runCatching { make(k, o.getJSONObject(k)) }.getOrNull() }
    }

    private const val WANTS = 10
    private const val OTHER = 11

    private fun tell(ctx: Context, n: News) {
        val (title, body) = when (n) {
            is News.Wants -> "${n.ask.name} asks for ${dayCount(n.ask.days)} off" to "Tap to say yes or no."
            is News.Knocks -> knock(n.name) to "Friends approve each other's days off."
            is News.Accepted -> "${n.name} accepted" to "You can ask them for days off from tomorrow."
            is News.Answered -> if (n.yes) "${n.ask.name} said yes" to "Nothing to solve until ${n.ask.to.plusDays(1).short()}. Take care."
                else "${n.ask.name} said no" to "Today's goal stays as it is."
        }
        val to = if (n is News.Answered) BreakActivity::class.java else FriendsActivity::class.java
        val open = PendingIntent.getActivity(ctx, if (n is News.Answered) 5 else 4,
            Intent(ctx, to).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val note = android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.sun))
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        val notes = ctx.getSystemService(NotificationManager::class.java)
        if (n is News.Wants) notes.notify(n.ask.id, WANTS, note) else notes.notify(title, OTHER, note)
    }

    fun invite(ctx: Context) = share(ctx, "Be my friend on DSA Everyday, so we can approve each other's days off. My friend code is " +
        "${showCode(Store.get(ctx).friendCode)}\n\nThe app: $APK")

    fun nudge(ctx: Context, ask: Ask) = share(ctx, "I asked you for ${dayCount(ask.days)} off on DSA Everyday. Can you open the app and answer?")

    private fun share(ctx: Context, words: String) =
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words), null))

    // Kept on the phone as text

    fun write(c: Circle): String = JSONObject()
        .put("friends", JSONArray(c.friends.map { JSONArray(listOf(it.id, it.name, it.bond.name, it.since)) }))
        .put("asks", JSONArray(c.asks.map(::list)))
        .put("mine", c.mine?.let(::list))
        .put("refusedBy", c.refusedBy).put("refusedOn", c.refusedOn?.toString()).toString()

    private fun list(a: Ask) = JSONArray(listOf(a.id, a.name, a.days, a.from.toString(), a.taken))
    private fun ask(a: JSONArray) = Ask(a.getString(0), a.getString(1), a.getInt(2), LocalDate.parse(a.getString(3)), a.getInt(4))

    fun read(json: String?): Circle {
        val o = JSONObject(json ?: return Circle())
        val f = o.getJSONArray("friends")
        val a = o.getJSONArray("asks")
        return Circle(
            List(f.length()) { f.getJSONArray(it).run { Friend(getString(0), getString(1), Bond.valueOf(getString(2)), getLong(3)) } },
            List(a.length()) { ask(a.getJSONArray(it)) },
            o.optJSONArray("mine")?.let(::ask),
            o.optString("refusedBy").ifEmpty { null },
            o.optString("refusedOn").ifEmpty { null }?.let(LocalDate::parse),
        )
    }
}

fun dayCount(n: Int) = if (n == 1) "1 day" else "$n days"

/** Does something online and then shows the result, or says why it didn't work. */
fun Activity.online(work: () -> Unit, done: (failed: String?) -> Unit) {
    thread {
        val failed = try {
            work()
            null
        } catch (e: Friends.Problem) {
            e.message
        } catch (e: Exception) {
            android.util.Log.w("Friends", e)
            "That didn't work. Check your internet and try again."
        }
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (failed != null) Toast.makeText(this, failed, Toast.LENGTH_LONG).show()
            done(failed)
        }
    }
}
