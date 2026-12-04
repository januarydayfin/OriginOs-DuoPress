package com.krayapp.duopress.platform

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistantHistoryContractTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val pm get() = app.packageManager
    private val component get() = ComponentName(app.packageName, "com.krayapp.duopress.AssistantHistoryActivity")

    @Test
    fun assistantComponentIsOffByDefaultAndTogglingOnlyChangesItsOwnResolution() {
        val original = pm.getComponentEnabledSetting(component)
        val control = AndroidAssistantHistoryControl(app)
        val wallet = resolvesOwn("vivo.intent.action.NFC_BUS_SWINGSPLASH")
        val baseApp = resolvesOwn("vivo.intent.action.NFC_BASEAPP_SWIPE_ACTIVITY")
        try {
            pm.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
            assertFalse(control.isEnabled())
            assertFalse(resolvesOwn("vivo.intent.action.assistant.suggestionspace"))
            assertTrue(control.setEnabled(true))
            assertTrue(resolvesOwn("vivo.intent.action.assistant.suggestionspace"))
            assertFalse(control.setEnabled(false))
            assertFalse(resolvesOwn("vivo.intent.action.assistant.suggestionspace"))
            assertTrue(wallet)
            assertTrue(baseApp)
            assertTrue(resolvesOwn("vivo.intent.action.NFC_BUS_SWINGSPLASH"))
            assertTrue(resolvesOwn("vivo.intent.action.NFC_BASEAPP_SWIPE_ACTIVITY"))
        } finally {
            pm.setComponentEnabledSetting(component, original, PackageManager.DONT_KILL_APP)
        }
    }

    private fun resolvesOwn(action: String): Boolean =
        pm.queryIntentActivities(
            Intent(action).addCategory(Intent.CATEGORY_DEFAULT).setPackage(app.packageName),
            PackageManager.MATCH_DEFAULT_ONLY,
        ).any { it.activityInfo.packageName == app.packageName }
}
