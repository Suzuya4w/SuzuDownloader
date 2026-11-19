package com.suzu.downloader.ui.util

import android.content.Context
import com.suzu.downloader.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateFormatter {
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    fun formatTime(timestamp: Long): String {
        return timeFormat.format(Date(timestamp))
    }

    fun getDateGroupHeader(
        timestamp: Long,
        context: Context? = null,
        todayLabel: String? = null,
        yesterdayLabel: String? = null,
    ): String {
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

        val resolvedToday = todayLabel ?: context?.getString(R.string.date_today) ?: "Hari Ini"
        val resolvedYesterday = yesterdayLabel ?: context?.getString(R.string.date_yesterday) ?: "Kemarin"
        val activeLocale = context?.let {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                it.resources.configuration.locales[0]
            } else {
                @Suppress("DEPRECATION")
                it.resources.configuration.locale
            }
        } ?: Locale.getDefault()

        return when (itemDayCal.timeInMillis) {
            todayCal.timeInMillis -> resolvedToday
            yesterdayCal.timeInMillis -> resolvedYesterday
            else -> {
                val dayMonthFormat = SimpleDateFormat("d MMMM", activeLocale)
                val fullDateFormat = SimpleDateFormat("d MMMM yyyy", activeLocale)
                if (now.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR)) {
                    dayMonthFormat.format(Date(timestamp))
                } else {
                    fullDateFormat.format(Date(timestamp))
                }
            }
        }
    }

    fun formatRelativeTime(context: Context, timestamp: Long): String {
        val now = System.currentTimeMillis()
        val diff = now - timestamp
        val minutes = diff / (60 * 1000)
        val hours = diff / (60 * 60 * 1000)
        val days = diff / (24 * 60 * 60 * 1000)

        return when {
            minutes < 1 -> context.getString(R.string.time_just_now)
            minutes < 60 -> context.getString(R.string.time_minutes_ago, minutes.toInt())
            hours < 24 -> context.getString(R.string.time_hours_ago, hours.toInt())
            days == 1L -> context.getString(R.string.date_yesterday)
            days < 7 -> context.getString(R.string.time_days_ago, days.toInt())
            else -> getDateGroupHeader(timestamp, context)
        }
    }
}
