package com.dsaeveryday.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The few Firebase calls that friends need, made directly so the app stays small. What anyone may read or change
 * is decided by firebase/database.rules.json, not here. Blocking: call it off the main thread.
 */
object Cloud {
    /** Firebase understood and said no. */
    class Refused(val code: Int, val why: String) : IOException("$code $why")

    /** An anonymous account. [refresh] gets a new short-lived pass whenever one is needed. */
    data class Account(val id: String, val refresh: String)

    /** False in a copy of the app built without a Firebase project. */
    val on = BuildConfig.FIREBASE_DB.isNotEmpty()

    private var pass = ""
    private var passFor = ""
    private var passUntil = 0L

    fun signUp(): Account {
        val r = JSONObject(http("POST", "${BuildConfig.FIREBASE_ACCOUNTS}/accounts:signUp?key=${BuildConfig.FIREBASE_KEY}", """{"returnSecureToken":true}"""))
        keep(r.getString("localId"), r.getString("idToken"), r.getString("expiresIn"))
        return Account(r.getString("localId"), r.getString("refreshToken"))
    }

    fun delete(a: Account) {
        http("POST", "${BuildConfig.FIREBASE_ACCOUNTS}/accounts:delete?key=${BuildConfig.FIREBASE_KEY}", JSONObject().put("idToken", pass(a)).toString())
    }

    /** The value at [path] as JSON, "null" if there is none. */
    fun get(a: Account, path: String) = http("GET", at(a, path))

    fun put(a: Account, path: String, json: String) { http("PUT", at(a, path), json) }

    /** Changes several places at once, or none of them if one isn't allowed. A null removes. */
    fun change(a: Account, values: Map<String, Any?>) {
        val o = JSONObject()
        values.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        http("PATCH", at(a, ""), o.toString())
    }

    private fun at(a: Account, path: String) = "${BuildConfig.FIREBASE_DB}/$path.json?auth=${pass(a)}"

    @Synchronized
    private fun pass(a: Account): String {
        if (passFor != a.id || System.currentTimeMillis() > passUntil) {
            val r = JSONObject(http(
                "POST", "${BuildConfig.FIREBASE_TOKENS}/token?key=${BuildConfig.FIREBASE_KEY}",
                "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(a.refresh, "UTF-8"), "application/x-www-form-urlencoded",
            ))
            keep(a.id, r.getString("id_token"), r.getString("expires_in"))
        }
        return pass
    }

    @Synchronized
    private fun keep(id: String, token: String, seconds: String) {
        pass = token
        passFor = id
        passUntil = System.currentTimeMillis() + (seconds.toLong() - 120) * 1000
    }

    private fun http(method: String, url: String, body: String? = null, type: String = "application/json"): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        // Java's own client doesn't know PATCH, so Firebase accepts it under another name.
        c.requestMethod = if (method == "PATCH") "POST" else method
        if (method == "PATCH") c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", type)
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        // Read to the end and not disconnected, so the next call can reuse the connection.
        val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code >= 400) throw Refused(code, text)
        return text
    }
}
