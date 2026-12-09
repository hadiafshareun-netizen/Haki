package com.airhockey.game

const val TABLE_M = 40f
const val TW = FW + 2 * TABLE_M
const val TH = FH + 2 * TABLE_M

/** price = 0 means free (prices can be added later) */
class TableInfo(val name: String, val price: Int, val light: Boolean)

object Tables {
    val list = listOf(
        TableInfo("آبی نئونی", 0, false),
        TableInfo("جنگل زمرد", 0, false),
        TableInfo("چوب ایرانی", 0, false),
        TableInfo("کرم سلطنتی", 0, true),
        TableInfo("نقره‌ای سرمه‌ای", 0, false),
        TableInfo("سرمه‌ای طلایی", 0, false),
        TableInfo("شاهانه بوردو", 0, false)
    )
}

/** mallet skins; price = 0 means free (prices can be added later) */
class SkinInfo(val name: String, val price: Int)

object Skins {
    val list = listOf(
        SkinInfo("دسته ۱ — بنفش سلطنتی", 0),
        SkinInfo("دسته ۲ — آبی سلطنتی", 0),
        SkinInfo("دسته ۳ — زمردی طلایی", 0),
        SkinInfo("دسته ۴ — بوردو و رزگلد", 0),
        SkinInfo("دسته ۵ — سرمه‌ای نقره‌ای", 0),
        SkinInfo("دسته ۶ — تاج بوردو", 0),
        SkinInfo("دسته ۷ — ستاره بوردو", 0),
        SkinInfo("دسته ۸ — افتخار", 0),
        SkinInfo("دسته ۹ — نئون بنفش", 0),
        SkinInfo("دسته ۱۰ — صدفی", 0),
        SkinInfo("دسته ۱۱ — سبز طلایی", 0),
        SkinInfo("دسته ۱۲ — آبی نقره‌ای", 0),
        SkinInfo("دسته ۱۳ — خورشید نارنجی", 0)
    )
}
