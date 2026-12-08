package com.airhockey.game

import android.content.Context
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
    val winText: String get() = "برد 🏆"
    val loseText: String get() = "باخت 💔"

    val coins: Int get() = p.getInt("coins", 0)
    val wins: Int get() = p.getInt("wins", 0)
    val losses: Int get() = p.getInt("losses", 0)
    fun history(): List<String> = (p.getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }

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
