package com.airhockey.game

import android.content.Context
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("ah", Context.MODE_PRIVATE)

    var name: String
        get() = p.getString("name", "") ?: ""
        set(v) { p.edit().putString("name", v).apply() }
    var table: Int
        get() = p.getInt("table", 0).coerceIn(0, Tables.list.size - 1)
        set(v) { p.edit().putInt("table", v).apply() }
    var winText: String
        get() = (p.getString("win", "") ?: "").ifBlank { "برد 🏆" }
        set(v) { p.edit().putString("win", v.trim()).apply() }
    var loseText: String
        get() = (p.getString("lose", "") ?: "").ifBlank { "باخت 💔" }
        set(v) { p.edit().putString("lose", v.trim()).apply() }

    val coins: Int get() = p.getInt("coins", 0)
    val wins: Int get() = p.getInt("wins", 0)
    val losses: Int get() = p.getInt("losses", 0)
    fun history(): List<String> = (p.getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }

    private fun hash(pin: String): String =
        MessageDigest.getInstance("SHA-256").digest(("ah-v1:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun hasPin(): Boolean = (p.getString("pin", "") ?: "").isNotEmpty()
    fun setPin(pin: String) { p.edit().putString("pin", hash(pin)).apply() }
    fun checkPin(pin: String): Boolean = hash(pin) == (p.getString("pin", "") ?: "")

    /** only Bluetooth matches are recorded */
    fun addMatch(opp: String, won: Boolean, my: Int, op: Int, log: List<String>, gain: Int) {
        val d = SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date())
        val res = if (won) winText else loseText
        val line = "$d | ${opp.replace('\n', ' ')} | $res $my-$op | ${log.joinToString(", ")} | 🪙+$gain"
        val all = (listOf(line) + history()).take(30)
        p.edit()
            .putString("hist", all.joinToString("\n"))
            .putInt("coins", coins + gain)
            .putInt("wins", wins + if (won) 1 else 0)
            .putInt("losses", losses + if (won) 0 else 1)
            .apply()
    }
}
