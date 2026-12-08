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
    val coins: Int get() = p.getInt("coins", 0)
    val wins: Int get() = p.getInt("wins", 0)
    val losses: Int get() = p.getInt("losses", 0)
    fun history(): List<String> = (p.getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }

    fun addMatch(opp: String, won: Boolean, my: Int, op: Int, log: List<String>, bt: Boolean, gain: Int) {
        val d = SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date())
        val line = "$d | ${opp.replace('\n', ' ')} | ${if (won) "برد" else "باخت"} $my-$op | ${log.joinToString(", ")}" +
            if (bt) " | بلوتوث 🪙+$gain" else " | ربات"
        val all = (listOf(line) + history()).take(30)
        p.edit()
            .putString("hist", all.joinToString("\n"))
            .putInt("coins", coins + gain)
            .putInt("wins", wins + if (won) 1 else 0)
            .putInt("losses", losses + if (won) 0 else 1)
            .apply()
    }
}
