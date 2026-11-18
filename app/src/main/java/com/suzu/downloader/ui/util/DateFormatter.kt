package com.suzu.downloader.ui.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateFormatter {
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dayMonthFormat = SimpleDateFormat("d MMMM", Locale.forLanguageTag("id-ID"))
    private val fullDateFormat = SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("id-ID"))

    fun formatTime(timestamp: Long): String {
        return timeFormat.format(Date(timestamp))
    }

    fun getDateGroupHeader(timestamp: Long): String {
        val now = Calendar.getInstance()
        val itemCal = Calendar.getInstance().apply { timeInMillis = timestamp }

        val todayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val yesterdayCal = (todayCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }

        val itemDayCal = Calendar.getInstance().apply {
            timeInMillis = timestamp
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        return when (itemDayCal.timeInMillis) {
            todayCal.timeInMillis -> "Hari Ini"
            yesterdayCal.timeInMillis -> "Kemarin"
            else -> {
                if (now.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR)) {
                    dayMonthFormat.format(Date(timestamp))
                } else {
                    fullDateFormat.format(Date(timestamp))
                }
            }
        }
    }
}
