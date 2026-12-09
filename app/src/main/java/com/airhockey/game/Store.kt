package com.airhockey.game

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("ah", Context.MODE_PRIVATE)

    /** true if the saved scores were edited from outside the app (they are reset) */
    var tampered = false
        private set

    var name: String
        get() = p.getString("name", "") ?: ""
        set(v) { p.edit().putString("name", v.take(16)).apply() }
    var table: Int
        get() = p.getInt("table", 0).coerceIn(0, Tables.list.size - 1)
        set(v) { p.edit().putInt("table", v).apply() }
    var skin: Int
        get() = p.getInt("skin", 0).coerceIn(0, Skins.list.size - 1)
        set(v) { p.edit().putInt("skin", v).apply() }
    val winText: String get() = "برد 🏆"
    val loseText: String get() = "باخت 💔"

    val coins: Int get() = p.getInt("coins", 0)
    val wins: Int get() = p.getInt("wins", 0)
    val losses: Int get() = p.getInt("losses", 0)
    fun history(): List<String> = (p.getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }

    // ---- integrity: scores are signed with a key that lives in the Android Keystore ----
    private fun key(): SecretKey? = try {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        val ex = ks.getKey("ah_mac", null)
        if (ex is SecretKey) ex else {
            val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
            kg.init(KeyGenParameterSpec.Builder("ah_mac", KeyProperties.PURPOSE_SIGN).build())
            kg.generateKey()
        }
    } catch (ex: Exception) {
        null
    }

    private fun sign(s: String): String? = try {
        val k = key()
        if (k == null) null else {
            val m = Mac.getInstance("HmacSHA256")
            m.init(k)
            Base64.encodeToString(m.doFinal(s.toByteArray()), Base64.NO_WRAP)
        }
    } catch (ex: Exception) {
        null
    }

    private fun payload(): String = "$coins|$wins|$losses|" + (p.getString("hist", "") ?: "")

    private fun resign() {
        val sg = sign(payload())
        if (sg != null) p.edit().putString("sig", sg).apply()
    }

    init {
        val saved = p.getString("sig", null)
        val cur = sign(payload())
        if (saved == null) {
            resign()
        } else if (cur != null && !MessageDigest.isEqual(saved.toByteArray(), cur.toByteArray())) {
            p.edit().putInt("coins", 0).putInt("wins", 0).putInt("losses", 0).putString("hist", "").apply()
            resign()
            tampered = true
        }
    }

    /** only Bluetooth matches are recorded */
    fun addMatch(opp: String, won: Boolean, my: Int, op: Int, log: List<String>, gain: Int) {
        val d = SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date())
        val res = if (won) winText else loseText
        val line = "$d | ${opp.replace('\n', ' ').take(16)} | $res $my-$op | ${log.joinToString(", ")} | 🪙+$gain"
        val all = (listOf(line) + history()).take(30)
        p.edit()
            .putString("hist", all.joinToString("\n"))
            .putInt("coins", coins + gain)
            .putInt("wins", wins + if (won) 1 else 0)
            .putInt("losses", losses + if (won) 0 else 1)
            .commit()
        resign()
    }
}
