package com.suzu.downloader.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class DateFormatterTest {

    @Test
    fun testGetDateGroupHeader_today() {
        val now = System.currentTimeMillis()
        assertEquals("Hari Ini", DateFormatter.getDateGroupHeader(now))
    }

    @Test
    fun testGetDateGroupHeader_yesterday() {
        val yesterdayCal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }
        assertEquals("Kemarin", DateFormatter.getDateGroupHeader(yesterdayCal.timeInMillis))
    }

    @Test
    fun testFormatTime() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 30)
        }
        assertEquals("14:30", DateFormatter.formatTime(cal.timeInMillis))
    }
}
