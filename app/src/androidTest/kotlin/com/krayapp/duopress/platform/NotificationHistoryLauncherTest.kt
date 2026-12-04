package com.krayapp.duopress.platform

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationHistoryLauncherTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun historyIntentTargetsSettingsAndStartsWhenAvailable() {
        var launched: Intent? = null
        assertTrue(openNotificationHistory(context, canResolve = { true }, start = { launched = it }))
        val intent = checkNotNull(launched)
        assertEquals("android.settings.NOTIFICATION_HISTORY", intent.action)
        assertEquals("com.android.settings", intent.`package`)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun missingHistoryHandlerReturnsFalse() {
        assertFalse(openNotificationHistory(context, canResolve = { false }, start = { error("unexpected launch") }))
    }

    @Test
    fun securityRejectionReturnsFalse() {
        assertFalse(openNotificationHistory(context, canResolve = { true }, start = { throw SecurityException("blocked") }))
    }

    @Test
    fun handlerRemovedAfterResolutionReturnsFalse() {
        assertFalse(openNotificationHistory(
            context,
            canResolve = { true },
            start = { throw ActivityNotFoundException("removed") },
        ))
    }
}
