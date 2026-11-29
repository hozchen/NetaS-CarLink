package com.andrerinas.openheadunit.icoca

import android.icu.util.ChineseCalendar
import android.os.Build
import java.util.Calendar

/**
 * Lightweight zero-dependency Chinese lunar date formatter using Android's built-in ICU
 * ChineseCalendar (API 24+).
 */
object ChineseLunar {
    private val MONTHS = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月",
    )
    private val DAYS = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
    )
    private val WEEKDAYS = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

    fun formatLunar(timeMs: Long = System.currentTimeMillis()): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return ""
        return try {
            val cal = ChineseCalendar()
            cal.timeInMillis = timeMs
            val monthIdx = cal.get(ChineseCalendar.MONTH).coerceIn(0, 11)
            val dayIdx = (cal.get(ChineseCalendar.DAY_OF_MONTH) - 1).coerceIn(0, 29)
            val isLeap = cal.get(ChineseCalendar.IS_LEAP_MONTH) == 1
            "农历${if (isLeap) "闰" else ""}${MONTHS[monthIdx]}${DAYS[dayIdx]}"
        } catch (_: Throwable) {
            ""
        }
    }

    fun formatWeekday(cal: Calendar): String {
        val idx = (cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
        return WEEKDAYS[idx]
    }
}
