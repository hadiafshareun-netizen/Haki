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
    var soundOn: Boolean
        get() = p.getBoolean("snd", true)
        set(v) { p.edit().putBoolean("snd", v).apply() }
    var vibeOn: Boolean
        get() = p.getBoolean("vib", true)
        set(v) { p.edit().putBoolean("vib", v).apply() }
    var fxOn: Boolean
        get() = p.getBoolean("fx", true)
        set(v) { p.edit().putBoolean("fx", v).apply() }

    private fun getSet(key: String): MutableSet<Int> =
        (p.getString(key, "") ?: "").split(",").mapNotNull { it.toIntOrNull() }.toMutableSet()

    fun ownsTable(i: Int): Boolean = i == -1 || getSet("ot").contains(i)
    fun ownsSkin(i: Int): Boolean = i == -1 || getSet("os").contains(i)

    /** -1 = the free default table / mallet */
    var table: Int
        get() { val v = p.getInt("table", -1); return if (v in 0 until Tables.list.size && ownsTable(v)) v else -1 }
        set(v) { if (ownsTable(v)) p.edit().putInt("table", v).apply() }
    var skin: Int
        get() { val v = p.getInt("skin", -1); return if (v in 0 until Skins.list.size && ownsSkin(v)) v else -1 }
        set(v) { if (ownsSkin(v)) p.edit().putInt("skin", v).apply() }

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

    private fun oldPayload(): String = "$coins|$wins|$losses|" + (p.getString("hist", "") ?: "")

    private fun payload(): String =
        "$coins|$wins|$losses|" + (p.getString("ot", "") ?: "") + "|" + (p.getString("os", "") ?: "") + "|" + (p.getString("hist", "") ?: "")

    private fun resign() {
        val sg = sign(payload())
        if (sg != null) p.edit().putString("sig", sg).apply()
    }

    init {
        val saved = p.getString("sig", null)
        val cur = sign(payload())
        val old = sign(oldPayload())
        if (saved == null) {
            resign()
        } else if (old != null && MessageDigest.isEqual(saved.toByteArray(), old.toByteArray())) {
            resign()
        } else if (cur != null && !MessageDigest.isEqual(saved.toByteArray(), cur.toByteArray())) {
            p.edit().putInt("coins", 0).putInt("wins", 0).putInt("losses", 0).putString("hist", "")
                .putString("ot", "").putString("os", "").putInt("table", -1).putInt("skin", -1).apply()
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

    fun addCoins(n: Int) {
        p.edit().putInt("coins", coins + n).commit()
        resign()
    }

    fun buyTable(i: Int): Boolean {
        val t = Tables.list[i]
        if (t.coins <= 0 || ownsTable(i) || coins < t.coins) return false
        val st = getSet("ot"); st.add(i)
        p.edit().putInt("coins", coins - t.coins).putString("ot", st.joinToString(",")).commit()
        resign()
        return true
    }

    fun buySkin(i: Int): Boolean {
        val t = Skins.list[i]
        if (t.coins <= 0 || ownsSkin(i) || coins < t.coins) return false
        val st = getSet("os"); st.add(i)
        p.edit().putInt("coins", coins - t.coins).putString("os", st.joinToString(",")).commit()
        resign()
        return true
    }

    /** to be called only after a verified real-money purchase: unlock + bonus coins */
    fun grantTable(i: Int) {
        val st = getSet("ot"); st.add(i)
        p.edit().putString("ot", st.joinToString(",")).putInt("coins", coins + Tables.list[i].bonus).commit()
        resign()
    }

    fun grantSkin(i: Int) {
        val st = getSet("os"); st.add(i)
        p.edit().putString("os", st.joinToString(",")).putInt("coins", coins + Skins.list[i].bonus).commit()
        resign()
    }

    fun removeLoss(): Boolean {
        if (losses <= 0 || coins < Billing.REMOVE_LOSS_COST) return false
        p.edit().putInt("coins", coins - Billing.REMOVE_LOSS_COST).putInt("losses", losses - 1).commit()
        resign()
        return true
    }

    /** unlock without bonus coins (used when restoring old purchases) */
    fun restoreTable(i: Int) {
        val s2 = getSet("ot"); s2.add(i)
        p.edit().putString("ot", s2.joinToString(",")).commit()
        resign()
    }

    fun restoreSkin(i: Int) {
        val s2 = getSet("os"); s2.add(i)
        p.edit().putString("os", s2.joinToString(",")).commit()
        resign()
    }
}
