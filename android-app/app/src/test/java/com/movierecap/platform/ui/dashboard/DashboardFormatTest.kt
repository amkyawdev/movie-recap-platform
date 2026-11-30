package com.movierecap.platform.ui.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardFormatTest {

    private val now = 10_000_000_000L

    @Test
    fun `seconds show as just now`() {
        assertEquals("just now", formatAgo(now, now - 59_000))
        assertEquals("just now", formatAgo(now, now))
    }

    @Test
    fun `minutes and hours and days`() {
        assertEquals("1 min ago", formatAgo(now, now - 60_000))
        assertEquals("59 min ago", formatAgo(now, now - 59 * 60_000L))
        assertEquals("1 h ago", formatAgo(now, now - 60 * 60_000L))
        assertEquals("1 d ago", formatAgo(now, now - 25 * 3_600_000L))
    }

    @Test
    fun `future timestamps do not go negative`() {
        assertEquals("just now", formatAgo(now, now + 5_000))
    }

    @Test
    fun `durations are m ss past a minute`() {
        assertEquals("0s", formatDuration(0))
        assertEquals("42s", formatDuration(42_000))
        assertEquals("2:05", formatDuration(125_000))
    }
}
