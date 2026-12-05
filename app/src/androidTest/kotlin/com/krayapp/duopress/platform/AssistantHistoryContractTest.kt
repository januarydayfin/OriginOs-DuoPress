package com.krayapp.duopress.platform

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krayapp.duopress.AssistantHistoryActivity
import com.krayapp.duopress.PrefsHelper
import com.krayapp.duopress.R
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

    @Test
    fun assistantActivityRunsSavedSpecialAction() {
        val original = pm.getComponentEnabledSetting(component)
        val prefs = PrefsHelper.preferences(app)
        val previousAction = prefs.getString("assistant_action", null)
        val previousLog = prefs.getString("last_trigger_log", null)
        val actionId = "special:missing_assistant_action"
        try {
            assertTrue(AndroidAssistantHistoryControl(app).setEnabled(true))
            assertTrue(
                prefs.edit()
                    .putString("assistant_action", actionId)
                    .putString("last_trigger_log", "")
                    .commit(),
            )

            ActivityScenario.launch(AssistantHistoryActivity::class.java).use {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }

            val expectedStatus = app.getString(R.string.log_unknown_special, actionId)
            val log = PrefsHelper.getLastTriggerLog(app).orEmpty()
            assertTrue(log, log.endsWith("Target: $actionId\nStatus: $expectedStatus"))
        } finally {
            prefs.edit()
                .putString("assistant_action", previousAction)
                .putString("last_trigger_log", previousLog)
                .commit()
            pm.setComponentEnabledSetting(component, original, PackageManager.DONT_KILL_APP)
        }
    }

    private fun resolvesOwn(action: String): Boolean =
        pm.queryIntentActivities(
            Intent(action).addCategory(Intent.CATEGORY_DEFAULT).setPackage(app.packageName),
            PackageManager.MATCH_DEFAULT_ONLY,
        ).any { it.activityInfo.packageName == app.packageName }
}
