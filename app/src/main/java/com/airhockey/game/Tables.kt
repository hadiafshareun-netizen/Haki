package com.airhockey.game

const val TABLE_M = 40f
const val TW = FW + 2 * TABLE_M
const val TH = FH + 2 * TABLE_M

/** coins > 0: bought with game coins. toman > 0: bought with real money (Cafe Bazaar), bonus = coins given with it. */
class TableInfo(val name: String, val coins: Int, val toman: Int, val bonus: Int, val light: Boolean)

object Tables {
    val list = listOf(
        TableInfo("آبی نئونی", 200, 0, 0, false),
        TableInfo("جنگل زمرد", 500, 0, 0, false),
        TableInfo("چوب ایرانی", 300, 0, 0, false),
        TableInfo("کرم سلطنتی", 400, 0, 0, true),
        TableInfo("نقره‌ای سرمه‌ای", 0, 10000, 100, false),
        TableInfo("سرمه‌ای طلایی", 0, 10000, 100, false),
        TableInfo("شاهانه بوردو", 0, 10000, 100, false)
    )
}

class SkinInfo(val name: String, val coins: Int, val toman: Int, val bonus: Int)

object Skins {
    val list = listOf(
        SkinInfo("دسته ۱ — بنفش سلطنتی", 0, 5000, 50),
        SkinInfo("دسته ۲ — آبی سلطنتی", 0, 5000, 50),
        SkinInfo("دسته ۳ — زمردی طلایی", 0, 5000, 50),
        SkinInfo("دسته ۴ — بوردو و رزگلد", 0, 5000, 50),
        SkinInfo("دسته ۵ — سرمه‌ای نقره‌ای", 0, 5000, 50),
        SkinInfo("دسته ۶ — تاج بوردو", 200, 0, 0),
        SkinInfo("دسته ۷ — ستاره بوردو", 200, 0, 0),
        SkinInfo("دسته ۸ — افتخار", 200, 0, 0),
        SkinInfo("دسته ۹ — نئون بنفش", 100, 0, 0),
        SkinInfo("دسته ۱۰ — صدفی", 100, 0, 0),
        SkinInfo("دسته ۱۱ — سبز طلایی", 50, 0, 0),
        SkinInfo("دسته ۱۲ — آبی نقره‌ای", 50, 0, 0),
        SkinInfo("دسته ۱۳ — خورشید نارنجی", 50, 0, 0)
    )
}

/** Real-money purchases (Cafe Bazaar) are not connected yet; these are the product ids to define in the Bazaar panel. */
object Billing {
    /** Bazaar public RSA key, injected at build time from the BAZAAR_RSA secret */
    val RSA_KEY: String = BuildConfig.BAZAAR_RSA
    const val REMOVE_LOSS_COST = 25
    fun tableId(i: Int) = "table_$i"
    fun skinId(i: Int) = "skin_$i"
    fun coinsId(n: Int) = "coins_$n"
}

/** consumable coin packs: can be bought any number of times */
class CoinPack(val coins: Int, val toman: Int)

object CoinPacks {
    val list = listOf(CoinPack(1000, 10000), CoinPack(2500, 20000))
}
