package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.phone.WallClockReading
import java.time.DayOfWeek

object BengaliFormatters {

    private val BENGALI_DIGITS = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')

    private val MONTH_NAMES_BN = mapOf(
        1 to "জানুয়ারি",
        2 to "ফেব্রুয়ারি",
        3 to "মার্চ",
        4 to "এপ্রিল",
        5 to "মে",
        6 to "জুন",
        7 to "জুলাই",
        8 to "আগস্ট",
        9 to "সেপ্টেম্বর",
        10 to "অক্টোবর",
        11 to "নভেম্বর",
        12 to "ডিসেম্বর",
    )

    private val WEEKDAY_NAMES_BN = mapOf(
        DayOfWeek.SATURDAY to "শনিবার",
        DayOfWeek.SUNDAY to "রবিবার",
        DayOfWeek.MONDAY to "সোমবার",
        DayOfWeek.TUESDAY to "মঙ্গলবার",
        DayOfWeek.WEDNESDAY to "বুধবার",
        DayOfWeek.THURSDAY to "বৃহস্পতিবার",
        DayOfWeek.FRIDAY to "শুক্রবার",
    )

    fun toBengaliDigits(value: Int, minDigits: Int = 1): String {
        val raw = if (minDigits > 1) {
            value.toString().padStart(minDigits, '0')
        } else {
            value.toString()
        }
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if (ch in '0'..'9') {
                sb.append(BENGALI_DIGITS[ch - '0'])
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun partOfDayBn(hour24: Int): String = when (hour24) {
        in 4..5 -> "ভোর"
        in 6..11 -> "সকাল"
        in 12..15 -> "দুপুর"
        in 16..17 -> "বিকাল"
        in 18..19 -> "সন্ধ্যা"
        else -> "রাত"
    }

    fun formatTimeBn(clock: WallClockReading): String {
        val partOfDay = partOfDayBn(clock.hour24)
        val hour12 = when {
            clock.hour24 == 0 -> 12
            clock.hour24 > 12 -> clock.hour24 - 12
            else -> clock.hour24
        }
        val hourText = toBengaliDigits(hour12)
        val minuteText = toBengaliDigits(clock.minute, minDigits = 2)
        return "এখন $partOfDay ${hourText}টা ${minuteText} মিনিট।"
    }

    fun formatDateBn(clock: WallClockReading): String {
        val weekday = WEEKDAY_NAMES_BN[clock.dayOfWeek] ?: ""
        val month = MONTH_NAMES_BN[clock.monthOneBased] ?: toBengaliDigits(clock.monthOneBased)
        val dayText = toBengaliDigits(clock.dayOfMonth)
        val yearText = toBengaliDigits(clock.year)
        return "আজ $weekday, $dayText $month $yearText।"
    }

    fun formatBatteryBn(percentage: Int): String =
        "ব্যাটারি এখন ${toBengaliDigits(percentage)} শতাংশ।"
}
