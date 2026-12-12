package com.krayapp.duopress

import com.krayapp.duopress.platform.PREFERRED_GOOGLE_VOICE_SERVICE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsTriggerLogTest {
    @Test
    fun triggerLogKeepsFullAssistantComponentInStatusWhileBoundingExtrasAndTotal() {
        val longStatus = "Circle to Search: ассистент не открыл сессию после настройки ($PREFERRED_GOOGLE_VOICE_SERVICE)"
        val log = PrefsHelper.formatTriggerLog(
            timestamp = "2026-12-12 08:45:00",
            action = "vivo.intent.action.NFC_BUS_SWINGSPLASH",
            extras = listOf("long" to "x".repeat(200)),
            launchedTarget = PrefsHelper.SPECIAL_CIRCLE_TO_SEARCH,
            status = longStatus,
        )

        assertTrue(log.contains("Extras: long=${"x".repeat(97)}...; \n"))
        assertTrue(log.endsWith("Target: special:circle_to_search\nStatus: $longStatus"))

        val oversizedStatus = "s".repeat(400)
        val boundedStatusLog = PrefsHelper.formatTriggerLog(
            timestamp = "2026-12-12 08:45:00",
            action = null,
            extras = emptyList(),
            launchedTarget = null,
            status = oversizedStatus,
        )
        assertTrue(boundedStatusLog.endsWith("Status: ${"s".repeat(247)}..."))

        val manyExtras = (0 until 15).map { "extra$it" to "y".repeat(200) }
        val cappedLog = PrefsHelper.formatTriggerLog(
            timestamp = "2026-12-12 08:45:00",
            action = "legacy.action",
            extras = manyExtras,
            launchedTarget = "app:legacy",
            status = "ready",
        )
        assertEquals(1000, cappedLog.length)
        assertTrue(cappedLog.endsWith("..."))
    }
}
