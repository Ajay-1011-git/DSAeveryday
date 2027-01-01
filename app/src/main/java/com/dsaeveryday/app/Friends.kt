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

/** Everything about the partner, and requests to become one, that this phone knows. */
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
    /** Each person has one. Null as well while an older version has left several to choose from. */
    val partner get() = real.singleOrNull()
    val mustChoose get() = real.size > 1
    /** Your own request to become partners, until they accept. */
    val sent get() = friends.firstOrNull { it.bond == Bond.SENT }
    /** Things only you can answer. */
    val waiting get() = asks.size + requests.size

    /**
     * The partner, if they may be asked today. Your [first] one can approve at once. A later one can't until the next
     * day, so nobody switches just to hear a yes, and after a no only the same partner can change it that day.
     */
    fun askable(today: LocalDate, first: String?, dayOf: (Long) -> LocalDate) =
        partner?.takeIf { (it.id == first || dayOf(it.since) < today) && (refusedOn != today || it.id == refusedBy) }

    /** With no partner to ask, a few days off can be taken alone. Not on the day of a no or of ending with someone, or that would be the way around them. */
    fun mayTakeAlone(today: LocalDate) = real.isEmpty() && refusedOn != today

    /** After removing [ids] yourself. Ending with your partner counts like their no: today, only they could change it. */
    fun without(ids: Collection<String>, today: LocalDate): Circle {
        val rest = copy(friends = friends.filter { it.id !in ids })
        return if (real.isEmpty() || rest.real.isNotEmpty()) rest else rest.copy(refusedBy = real.first().id, refusedOn = today)
    }
    /** After leaving altogether. */
    fun left(today: LocalDate) = without(friends.map { it.id }, today).run { Circle(refusedBy = refusedBy, refusedOn = refusedOn) }

    /** What to tell about when [new] replaces this. */
    fun news(new: Circle): List<News> =
        new.asks.filter { a -> asks.none { it.id == a.id && it.from == a.from && it.days == a.days } }.map(News::Wants) +
            new.requests.filter { r -> friends.none { it.id == r.id } }.map { News.Knocks(it.name) } +
            new.real.filter { r -> friends.any { it.id == r.id && it.bond == Bond.SENT } }.map { News.Accepted(it.name) } +
            real.filter { r -> new.friends.none { it.id == r.id } }.map { News.Left(it.name) }
}

sealed interface News {
    data class Wants(val ask: Ask) : News
    data class Knocks(val name: String) : News
    data class Accepted(val name: String) : News
    data class Left(val name: String) : News
    data class Answered(val ask: Ask, val yes: Boolean) : News
}

/** Partners approve each other's days off. The code and the database call them friends, as version 2.2 did. */
object Friends {
    const val CHANNEL = "friends"
    const val LONGEST_NAME = 24
    /** No letters or digits that look alike. */
    private const val LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val APK = "https://github.com/Ajay-1011-git/DSAeveryday/raw/main/DSA-Everyday.apk"
    val NOW: JSONObject = JSONObject().put(".sv", "timestamp")

    fun cleanCode(typed: String) = typed.uppercase().filter { it in LETTERS }
    fun showCode(code: String) = code.chunked(4).joinToString("-")

    /** A sentence to show, for a call that failed. */
    class Problem(message: String) : Exception(message)

    // Joining and leaving

    fun join(ctx: Context, name: String) {
        val store = Store.get(ctx)
        val me = store.account ?: Cloud.signUp().also { store.account = it }
        for (attempt in 1..5) {
            val code = newCode()
            try {
                Cloud.put(me, "codes/$code", JSONObject.quote(me.id))
            } catch (e: Cloud.Refused) {
                // Someone already has this one.
                if (attempt < 5 && (e.code == 401 || e.code == 403)) continue
                throw e
            }
            store.friendName = name
            store.friendCode = code
            triedName = false
            publishName(store, me)
            return
        }
    }
    private val random = java.security.SecureRandom()
    fun newCode() = List(8) { LETTERS[random.nextInt(LETTERS.length)] }.joinToString("")

    /** Removes everything of yours that is online. */
    fun leave(ctx: Context) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        sync(ctx)
        val c = store.circle
        runCatching { Cloud.put(me, "names/${me.id}", "null") }
        Cloud.change(me, mapOf("codes/${store.friendCode}" to null) + c.friends.flatMap { gone(me, it.id) })
        // The browser still needs the account for everything else.
        if (store.sharing) {
            store.friendCode = ""
            store.namePublished = false
            store.changeCircle { it.left(store.rules.day(Store.now())) }
            return Share.sync(ctx)
        }
        Cloud.delete(me)
        forget(store)
    }

    private fun forget(store: Store) {
        store.account = null
        store.friendCode = ""
        store.namePublished = false
        store.changeCircle { it.left(store.rules.day(Store.now())) }
        Share.stop(store)
    }

    // Friend requests

    fun add(ctx: Context, typed: String) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        val code = cleanCode(typed)
        if (code.length != 8) throw Problem("A partner code has 8 letters and numbers.")
        if (code == store.friendCode) throw Problem("That's your own code. Enter your partner's.")
        val them = Cloud.get(me, "codes/$code").trim('"')
        if (them == "null") throw Problem("Nobody has the code ${showCode(code)}. Check it with them.")
        sync(ctx)
        val c = store.circle
        c.real.firstOrNull()?.let { throw Problem("${it.name} is your partner. Each person can have one.") }
        if (c.requests.any { it.id == them }) return accept(ctx, them)
        c.sent?.let { throw Problem("You've already asked ${it.name}. Take that back first.") }
        // Missing for someone who hasn't updated yet. The code does until they accept.
        val name = runCatching { JSONArray("[" + Cloud.get(me, "names/$them") + "]").optString(0) }.getOrNull()
            ?.takeIf { it.isNotEmpty() && it != "null" } ?: showCode(code)
        Cloud.change(me, mapOf("box/${me.id}/$them" to box(name, "sent"), "box/$them/${me.id}" to box(store.friendName, "got")))
        sync(ctx)
    }

    fun accept(ctx: Context, id: String) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        sync(ctx)
        val c = store.circle
        c.real.firstOrNull()?.let { throw Problem("${it.name} is your partner. Each person can have one.") }
        val name = c.requests.firstOrNull { it.id == id }?.name ?: throw Problem("They've taken this request back.")
        // Everyone else who asked, or was asked, is let go at the same moment.
        val others = c.friends.filter { it.id != id }
        Cloud.change(me, others.flatMap { gone(me, it.id) }.toMap() + mapOf("box/${me.id}/$id" to box(name, "friends"), "box/$id/${me.id}" to box(store.friendName, "friends")))
        settled(ctx, name)
        others.forEach { settled(ctx, it.name) }
        sync(ctx)
    }

    /** A request answered in the app needs no notification any more. */
    private fun settled(ctx: Context, name: String) = ctx.getSystemService(NotificationManager::class.java).cancel(knock(name), OTHER)
    private fun knock(name: String) = "$name wants to be your partner"

    private fun box(name: String, state: String) = JSONObject().put("name", name).put("state", state).put("since", NOW)

    /** Ends a partnership, or turns down or takes back a request. */
    fun remove(ctx: Context, id: String) = remove(ctx, listOf(id))

    /** Keeps one of several friends that an older version allowed. */
    fun choose(ctx: Context, id: String) = remove(ctx, Store.get(ctx).circle.real.map { it.id } - id)

    private fun remove(ctx: Context, ids: List<String>) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        Cloud.change(me, ids.flatMap { gone(me, it) }.toMap())
        store.circle.friends.filter { it.id in ids }.forEach { settled(ctx, it.name) }
        // Before the sync, so it isn't reported as news.
        store.changeCircle { it.without(ids, store.rules.day(Store.now())) }
        sync(ctx)
    }

    /** Lets whoever has your code see who they're asking. Refused until the project's newest rules are published. */
    private fun publishName(store: Store, me: Cloud.Account) {
        if (store.namePublished || triedName) return
        triedName = true
        runCatching { Cloud.put(me, "names/${me.id}", JSONObject.quote(store.friendName)) }.onSuccess { store.namePublished = true }
    }
    private var triedName = false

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
        ctx.getSystemService(NotificationManager::class.java).cancel("ended", OTHER)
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
        val store = Store.get(ctx)
        // A change made here reaches the browser within seconds.
        val news = store.sharing && store.dirty
        if (now - polledAt < (if (news) 3_000 else 20_000) && polledAt != 0L) return
        if (store.friendCode.isEmpty() && !store.sharing || !news && now - polledAt < 120_000 && polledAt != 0L && store.circle.mine == null) return
        polledAt = now
        if (busy.compareAndSet(false, true)) thread { try { quietly(ctx) } finally { busy.set(false) } }
    }

    /** For callers that have something better to do than report a lost connection. */
    fun quietly(ctx: Context) { runCatching { sync(ctx) } }

    @Synchronized
    fun sync(ctx: Context) {
        val store = Store.get(ctx)
        if (!Cloud.on) return
        val me = store.account ?: return
        // First, so an answer the browser has already dealt with isn't mistaken for a request taken back.
        Share.sync(ctx)
        if (store.friendCode.isEmpty()) return
        publishName(store, me)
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
        if (store.firstPartner == null) fresh.partner?.let { store.firstPartner = it.id }
        // Saved before it is cleared online, here and for the browser, so an answer can't get lost in between.
        store.changeCircle { if (it.mine == mine) fresh else fresh.copy(mine = it.mine) }
        if (mine != null && fresh.mine == null) Share.sync(ctx)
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
    const val OTHER = 11

    private fun tell(ctx: Context, n: News) {
        val (title, body) = when (n) {
            is News.Wants -> "${n.ask.name} asks for ${dayCount(n.ask.days)} off" to "Tap to say yes or no."
            is News.Knocks -> knock(n.name) to "Partners approve each other's days off."
            is News.Accepted -> "${n.name} is your partner now" to "You approve each other's days off."
            is News.Left -> "${n.name} is no longer your partner" to "Add someone else to approve your days off."
            is News.Answered -> if (n.yes) "${n.ask.name} said yes" to "Nothing to solve until ${n.ask.to.plusDays(1).short()}. Take care."
                else "${n.ask.name} said no" to "Today's goal stays as it is."
        }
        val note = note(ctx, title, body, timeOff = n is News.Answered)
        val notes = ctx.getSystemService(NotificationManager::class.java)
        if (n is News.Wants) notes.notify(n.ask.id, WANTS, note) else notes.notify(title, OTHER, note)
    }

    fun tellFreeCareEnded(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
        .notify("ended", OTHER, if (Store.get(ctx).circle.real.isEmpty()) note(ctx, "Your days off have ended", "You can take ${Rules.ALONE} in any 30 days. A partner can approve more.", timeOff = true)
            else note(ctx, "Your days off need a yes", "Ask your partner to continue them, today included.", timeOff = true))

    private fun note(ctx: Context, title: String, body: String, timeOff: Boolean): android.app.Notification {
        val to = if (timeOff) BreakActivity::class.java else FriendsActivity::class.java
        val open = PendingIntent.getActivity(ctx, if (timeOff) 5 else 4,
            Intent(ctx, to).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        return android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.sun))
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    }

    fun invite(ctx: Context) = share(ctx, "Be my partner on DSA Everyday, so we can approve each other's days off. My partner code is " +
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
