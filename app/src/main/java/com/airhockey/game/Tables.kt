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
