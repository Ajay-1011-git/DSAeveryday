package com.dsaeveryday.app

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/** The lists to choose from. A solved problem counts on every list it is part of. */
enum class ProblemList(val title: String, val file: Int, val about: String) {
    NEETCODE_150("NeetCode 150", R.raw.neetcode150, "The core interview patterns"),
    NEETCODE_250("NeetCode 250", R.raw.neetcode250, "The same 150, plus 100 more to build up each pattern"),
}

/** Settings and progress, kept on the phone in SharedPreferences. */
class Store private constructor(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("dsa", Context.MODE_PRIVATE)

    private val loaded = mutableMapOf<ProblemList, List<Problem>>()
    val problems: List<Problem> get() = problems(list)

    @Synchronized
    fun problems(of: ProblemList) = loaded.getOrPut(of) {
        ctx.resources.openRawResource(of.file).bufferedReader().readLines().filter { it.isNotBlank() }.map {
            val f = it.split('\t')
            Problem(f[0], f[1], f[2], f[3], f[4], f[5] == "1")
        }
    }

    var list: ProblemList
        get() = ProblemList.entries.firstOrNull { it.name == prefs.getString("list", null) } ?: ProblemList.NEETCODE_150
        set(v) {
            if (v == list) return
            prefs.edit().putString("list", v.name).apply()
            // Look at recent solutions again, in case some of them are only on the new list.
            update { it.copy(lastProcessed = 0) }
        }

    /** False only during the first walkthrough. Nothing is locked and everything can be changed until it ends. */
    var setupDone: Boolean
        // Anyone who set the app up before the walkthrough existed is already done.
        get() = prefs.getBoolean("setupDone", false) || !prefs.contains("setupStep") && username.isNotEmpty()
        set(v) = prefs.edit().putBoolean("setupDone", v).apply()
    /** Where to continue if the walkthrough is left halfway. */
    var setupStep: Int
        get() = prefs.getInt("setupStep", 0)
        set(v) = prefs.edit().putInt("setupStep", v).apply()

    /** How far someone has come in allowing the app lock, kept because Android may close the app meanwhile. */
    var lockPath: String?
        get() = prefs.getString("lockPath", null)
        set(v) = prefs.edit().putString("lockPath", v).apply()

    var username: String
        get() = prefs.getString("username", "")!!
        set(v) = prefs.edit().putString("username", v).apply()
    var blocked: Set<String>
        get() = prefs.getStringSet("blocked", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("blocked", v).apply()
    private var goals: Goal
        get() = prefs.getInt("goalLater", 0).let { later ->
            if (later > 0) Goal(prefs.getInt("goal", 3), later, LocalDate.ofEpochDay(prefs.getLong("goalFrom", 0))) else Goal(prefs.getInt("goal", 3))
        }
        set(v) = prefs.edit().putInt("goal", v.now).putInt("goalLater", v.later ?: 0).putLong("goalFrom", v.from?.toEpochDay() ?: 0).apply()
    private fun today() = Rules(emptyList(), Config(dayStartHour = dayStartHour)).day(now())
    val goal: Int get() = goals.on(today())
    /** The number chosen last. Differs from [goal] while a lower one waits for the next day. */
    val chosenGoal: Int get() = goals.chosen
    fun changeGoal(to: Int) { goals = goals.change(to, today(), mayRelax()) }
    var dayStartHour: Int
        get() = prefs.getInt("dayStart", 6)
        set(v) = prefs.edit().putInt("dayStart", v).apply()
    var hasPremium: Boolean
        get() = prefs.getBoolean("premium", false)
        set(v) = prefs.edit().putBoolean("premium", v).apply()
    /** Minutes after midnight. */
    var reminder: Int
        get() = prefs.getInt("reminder", 18 * 60)
        set(v) = prefs.edit().putInt("reminder", v).apply()

    var style: Style
        get() = Style.entries.firstOrNull { it.name == prefs.getString("style", null) } ?: Style.TILES
        set(v) = prefs.edit().putString("style", v.name).apply()
    var wallpaperOn: Boolean
        get() = prefs.getBoolean("wallpaperOn", false)
        set(v) = prefs.edit().putBoolean("wallpaperOn", v).apply()
    /** The picture we last set, so a picture chosen by the owner is never overwritten. */
    var wallpaperId: Int
        get() = prefs.getInt("wallpaperId", 0)
        set(v) = prefs.edit().putInt("wallpaperId", v).apply()
    var wallpaperKey: String
        get() = prefs.getString("wallpaperKey", "")!!
        set(v) = prefs.edit().putString("wallpaperKey", v).apply()
    var wallpaperChecked: Long
        get() = prefs.getLong("wallpaperChecked", 0)
        set(v) = prefs.edit().putLong("wallpaperChecked", v).apply()
    var askedNotifications: Boolean
        get() = prefs.getBoolean("askedNotifications", false)
        set(v) = prefs.edit().putBoolean("askedNotifications", v).apply()

    /** The newest version found, as written in latest.txt. */
    var update: String?
        get() = prefs.getString("update", null)
        set(v) = prefs.edit().putString("update", v).apply()
    var updateChecked: Long
        get() = prefs.getLong("updateChecked", 0)
        set(v) = prefs.edit().putLong("updateChecked", v).apply()
    /** The day "later" was chosen. */
    var updateLater: Long
        get() = prefs.getLong("updateLater", 0)
        set(v) = prefs.edit().putLong("updateLater", v).apply()
    /** Set just before Android replaces the app, which may close it at any moment. */
    var updating: Boolean
        get() = prefs.getBoolean("updating", false)
        set(v) { prefs.edit().putBoolean("updating", v).commit() }

    /** The anonymous online account, made only when someone starts using friends. */
    var account: Cloud.Account?
        get() = prefs.getString("cloudId", null)?.let { Cloud.Account(it, prefs.getString("cloudRefresh", "")!!) }
        set(v) = prefs.edit().putString("cloudId", v?.id).putString("cloudRefresh", v?.refresh).apply()
    var friendName: String
        get() = prefs.getString("friendName", "")!!
        set(v) = prefs.edit().putString("friendName", v).apply()
    /** Empty until someone starts using friends. */
    var friendCode: String
        get() = prefs.getString("friendCode", "")!!
        set(v) = prefs.edit().putString("friendCode", v).apply()
    var namePublished: Boolean
        get() = prefs.getBoolean("namePublished", false)
        set(v) = prefs.edit().putBoolean("namePublished", v).apply()
    /** Kept even after they're gone, so there is only ever one first partner. */
    var firstPartner: String?
        get() = prefs.getString("firstPartner", null)
        set(v) = prefs.edit().putString("firstPartner", v).apply()

    /**
     * Once after updating to 2.4: ends days off nobody agreed to. True if some were still going on.
     * Versions 2.2 and 2.3 didn't write down which ones a friend approved, but none could be before 30 December 2026.
     */
    @Synchronized
    fun endFreeCare(): Boolean {
        if (prefs.getBoolean("freeCareEnded", false)) return false
        val before = state()
        val after = update { s -> rules.endFreeCare(s, now(), alone = circle.real.isEmpty()) { friendCode.isNotEmpty() && it.from >= LocalDate.of(2026, 12, 30) } }
        prefs.edit().putBoolean("freeCareEnded", true).apply()
        return after != before && rules.breakToday(after, now())?.why != Away.CARE
    }

    val circle: Circle get() = Friends.read(prefs.getString("circle", null))
    @Synchronized
    fun changeCircle(change: (Circle) -> Circle) = prefs.edit().putString("circle", Friends.write(change(circle))).apply()

    val rules get() = Rules(problems, Config(goal, dayStartHour, hasPremium))

    /** Nothing is blocked until there is an account to check, so setup can never trap you. */
    val ready get() = username.isNotEmpty() && setupDone

    /** A trip or day off: no goal, no reminders. */
    fun onBreak() = rules.breakToday(state(), now()) != null

    fun locked() = ready && rules.locked(state(), now())

    /** Rules can always be made stricter. They can only be relaxed before setup or once today is done. */
    fun mayRelax() = !ready || rules.doneToday(state(), now())

    @Synchronized
    fun state(): State = prefs.getString("state", null)?.let { Shared.readState(JSONObject(it)) } ?: State()

    @Synchronized
    fun update(change: (State) -> State): State {
        val s = change(state())
        prefs.edit().putString("state", Shared.write(s).toString()).commit()
        return s
    }

    // The browser

    /** True from the moment a code for the browser is made until it is unlinked. */
    var sharing: Boolean
        get() = prefs.getBoolean("sharing", false)
        set(v) = prefs.edit().putBoolean("sharing", v).apply()
    /** When the last code was made, in milliseconds. */
    var linkMade: Long
        get() = prefs.getLong("linkMade", 0)
        set(v) = prefs.edit().putLong("linkMade", v).apply()
    var browserLinked: Boolean
        get() = prefs.getBoolean("browserLinked", false)
        set(v) = prefs.edit().putBoolean("browserLinked", v).apply()
    /** What phone and browser last agreed on, and its number online. */
    val sharedBase: Shared? get() = prefs.getString("sharedBase", null)?.ifEmpty { null }?.let(Shared::read)
    val sharedRev: Long get() = prefs.getLong("sharedRev", 0)
    fun agreed(on: Shared?, rev: Long) = prefs.edit().putString("sharedBase", on?.write() ?: "").putLong("sharedRev", rev).apply()

    /** Something the browser should hear about has changed. */
    @Volatile var dirty = false
    private val watch = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key in SHARED) dirty = true }
    init { prefs.registerOnSharedPreferenceChangeListener(watch) }

    @Synchronized
    fun shared() = circle.let { c ->
        Shared(state(), username, list.name, goals, dayStartHour, hasPremium, friendName, friendCode, c.mine, c.refusedBy, c.refusedOn, firstPartner, browserLinked)
    }

    /** Takes over the result of [merge], which is given what is here at this moment. */
    @Synchronized
    fun adopt(merge: (Shared) -> Shared): Shared {
        val old = shared()
        val new = merge(old)
        if (new == old) return new
        prefs.edit().putString("state", Shared.write(new.state).toString())
            .putString("username", new.username).putString("list", new.list)
            .putInt("goal", new.goal.now).putInt("goalLater", new.goal.later ?: 0).putLong("goalFrom", new.goal.from?.toEpochDay() ?: 0)
            .putInt("dayStart", new.dayStart).putBoolean("premium", new.premium)
            .putString("friendName", new.friendName).putString("friendCode", new.friendCode).putString("firstPartner", new.firstPartner)
            .putBoolean("browserLinked", new.browser).commit()
        changeCircle { if (new.friendCode.isEmpty()) Circle(refusedBy = new.refusedBy, refusedOn = new.refusedOn) else it.copy(mine = new.mine, refusedBy = new.refusedBy, refusedOn = new.refusedOn) }
        return new
    }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(ctx: Context) = instance ?: synchronized(this) {
            instance ?: Store(ctx.applicationContext).also { instance = it }
        }
        fun now() = System.currentTimeMillis() / 1000
        private val SHARED = setOf("state", "username", "list", "goal", "goalLater", "goalFrom", "dayStart", "premium", "friendName", "friendCode", "circle", "firstPartner")
    }
}
