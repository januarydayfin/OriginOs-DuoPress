package com.krayapp.duopress

import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelFileDescriptor
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krayapp.duopress.platform.HandlerProbe
import com.krayapp.duopress.platform.HandlerRouting
import com.krayapp.duopress.platform.HandlerSnapshot
import com.krayapp.duopress.platform.HandlerStatus
import com.krayapp.duopress.platform.SwipeRoute
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class HandlerSetupDialogIntegrationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val prefs = PrefsHelper.preferences(context)
    private val handlerOptOutKey = "skip_handler_setup_dialog"
    private val vendorOptOutKey = "skip_unsupported_vendor_warning"
    private var originalHandlerOptOut: Boolean? = null
    private var originalVendorOptOut: Boolean? = null
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun clearOptOuts() {
        originalHandlerOptOut = prefs.getBoolean(handlerOptOutKey, false)
            .takeIf { prefs.contains(handlerOptOutKey) }
        originalVendorOptOut = prefs.getBoolean(vendorOptOutKey, false)
            .takeIf { prefs.contains(vendorOptOutKey) }
        assertTrue(prefs.edit().remove(handlerOptOutKey).remove(vendorOptOutKey).commit())
    }

    @After
    fun restoreOptOuts() {
        scenario?.close()
        MainActivity.dependenciesOverride = null
        val edit = prefs.edit()
        originalHandlerOptOut?.let { edit.putBoolean(handlerOptOutKey, it) } ?: edit.remove(handlerOptOutKey)
        originalVendorOptOut?.let { edit.putBoolean(vendorOptOutKey, it) } ?: edit.remove(vendorOptOutKey)
        assertTrue(edit.commit())
    }

    @Test
    fun unassignedRouteShowsDialogAndCloseIsImmediatelyAvailable() {
        launch(routing(HandlerStatus.ThisApp, HandlerStatus.NoSpecificHandler))

        awaitDialog()
        node(R.string.btn_close).assertIsEnabled().performClick()

        node(R.string.card_handler_title).assertDoesNotExist()
    }

    @Test
    fun assignedAndUnavailableRoutesDoNotShowDialog() {
        launch(routing(HandlerStatus.ThisApp, HandlerStatus.ThisApp))
        awaitText(R.string.actions_handler_current, context.getString(R.string.app_name))
        node(R.string.card_handler_title).assertDoesNotExist()

        launch(routing(HandlerStatus.OtherApp("example.other", "Other"), HandlerStatus.ThisApp))
        awaitText(R.string.actions_handler_current, "Other")
        node(R.string.card_handler_title).assertDoesNotExist()

        launch(routing(HandlerStatus.Unavailable, HandlerStatus.Unavailable))
        awaitText(R.string.actions_handler_unavailable)
        node(R.string.card_handler_title).assertDoesNotExist()
    }

    @Test
    fun ordinaryCloseSurvivesRecreateButNotNewLaunch() {
        val routing = routing(HandlerStatus.NoSpecificHandler, HandlerStatus.NoSpecificHandler)
        launch(routing)
        awaitDialog()
        node(R.string.btn_close).performClick()
        node(R.string.card_handler_title).assertDoesNotExist()

        requireNotNull(scenario).recreate()
        awaitText(R.string.actions_handler_no_specific)
        node(R.string.card_handler_title).assertDoesNotExist()

        launch(routing)
        awaitDialog()
    }

    @Test
    fun optOutSurvivesRecreateAndNewLaunch() {
        val routing = routing(HandlerStatus.NoSpecificHandler, HandlerStatus.NoSpecificHandler)
        launch(routing)
        awaitDialog()
        node(R.string.vendor_warning_opt_out).performClick()

        requireNotNull(scenario).recreate()
        awaitDialog()
        node(R.string.vendor_warning_opt_out).assertIsOn()
        node(R.string.btn_close).performClick()
        assertTrue(prefs.getBoolean(handlerOptOutKey, false))

        launch(routing)
        awaitText(R.string.actions_handler_no_specific)
        node(R.string.card_handler_title).assertDoesNotExist()
    }

    @Test
    fun vendorWarningIsShownBeforeHandlerSetup() {
        launch(routing(HandlerStatus.NoSpecificHandler, HandlerStatus.NoSpecificHandler), supported = false)

        node(R.string.vendor_warning_title).assertIsDisplayed()
        node(R.string.card_handler_title).assertDoesNotExist()
        awaitVendorCloseEnabled()
        node(R.string.btn_close).performClick()

        awaitDialog()
    }

    @Test
    fun backAndOutsideClickDoNotDismissHandlerSetup() {
        launch(routing(HandlerStatus.NoSpecificHandler, HandlerStatus.NoSpecificHandler))
        awaitDialog()

        input("keyevent KEYCODE_BACK")
        node(R.string.card_handler_title).assertIsDisplayed()
        input("tap 5 ${context.resources.displayMetrics.heightPixels / 2}")

        node(R.string.card_handler_title).assertIsDisplayed()
        node(R.string.btn_close).assertIsEnabled()
    }

    @Test
    fun dialogConfigureLaunchesSelectedRouteIntent() {
        launch(routing(HandlerStatus.ThisApp, HandlerStatus.NoSpecificHandler))
        awaitDialog()
        val action = SwipeRoute.BaseApp.action
        val filter = IntentFilter(action).apply { addCategory(Intent.CATEGORY_DEFAULT) }

        val intents = captureIntents {
            blockWithoutActivityResult(filter) {
                val configure = compose.onAllNodesWithText(context.getString(R.string.actions_configure_handler))
                configure[configure.fetchSemanticsNodes().lastIndex].performClick()
                compose.waitForIdle()
            }
        }

        val resolver = intents.single()
        assertEquals(action, resolver.action)
        assertEquals(setOf(Intent.CATEGORY_DEFAULT), resolver.categories)
        assertNull(resolver.component)
        assertNull(resolver.`package`)
    }

    private fun launch(routing: HandlerRouting, supported: Boolean = true) {
        scenario?.close()
        MainActivity.dependenciesOverride = {
            AppDependencies(
                it,
                handlerProbe = HandlerProbe { routing },
                isSupportedDevice = { supported },
                shizukuInstalled = { true },
            )
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun routing(wallet: HandlerStatus, baseApp: HandlerStatus) = HandlerRouting(
        wallet = HandlerSnapshot(wallet, emptyList()),
        baseApp = HandlerSnapshot(baseApp, emptyList()),
    )

    private fun awaitDialog() {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(context.getString(R.string.card_handler_title))
                .fetchSemanticsNodes().isNotEmpty()
        }
        node(R.string.card_handler_title).assertIsDisplayed()
    }

    private fun awaitText(@StringRes label: Int, vararg args: Any) {
        val text = context.getString(label, *args)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun awaitVendorCloseEnabled() {
        compose.waitUntil(6_000) {
            compose.onAllNodes(hasText(context.getString(R.string.btn_close)) and isEnabled())
                .fetchSemanticsNodes().isNotEmpty()
        }
        node(R.string.btn_close).assertIsEnabled()
    }

    private fun node(@StringRes label: Int) = compose.onNodeWithText(context.getString(label))

    private fun captureIntents(block: () -> Unit): List<Intent> {
        val intents = CopyOnWriteArrayList<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                intents += Intent(intent)
                return null
            }
        }
        instrumentation.addMonitor(monitor)
        return try {
            block()
            intents
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun blockWithoutActivityResult(filter: IntentFilter, block: () -> Unit) {
        val blocker = instrumentation.addMonitor(filter, null, true)
        try {
            block()
        } finally {
            instrumentation.removeMonitor(blocker)
        }
    }

    private fun input(args: String) {
        ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand("input $args"),
        ).use { it.readBytes() }
    }
}
