package com.krayapp.duopress

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krayapp.duopress.platform.AndroidShortcutGateway
import com.krayapp.duopress.platform.AssistantHistoryControl
import com.krayapp.duopress.platform.HandlerProbe
import com.krayapp.duopress.platform.HandlerRouting
import com.krayapp.duopress.platform.HandlerSnapshot
import com.krayapp.duopress.platform.HandlerStatus
import com.krayapp.duopress.platform.PermissionSendGate
import com.krayapp.duopress.platform.ShortcutControl
import com.krayapp.duopress.platform.ShortcutEntry
import com.krayapp.duopress.platform.ShortcutGateway
import com.krayapp.duopress.platform.ShortcutKind
import com.krayapp.duopress.platform.ShortcutPermissionStart
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposeAppIntegrationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val prefs = context.getSharedPreferences("vivo_swipe_stub_prefs", Context.MODE_PRIVATE)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private var originalTarget: String? = null
    private var originalAssistantAction: String? = null
    private val handlerSetupOptOutKey = "skip_handler_setup_dialog"
    private var originalHandlerSetupOptOut: Boolean? = null
    private lateinit var assistant: FakeAssistantControl

    @Before
    fun saveDebugTarget() {
        assertEquals("com.krayapp.duopress.debug", context.packageName)
        originalTarget = prefs.getString("target_package", null)
        originalAssistantAction = prefs.getString("assistant_action", null)
        originalHandlerSetupOptOut = prefs.getBoolean(handlerSetupOptOutKey, false)
            .takeIf { prefs.contains(handlerSetupOptOutKey) }
        assertTrue(prefs.edit().putBoolean(handlerSetupOptOutKey, true).commit())
        assistant = FakeAssistantControl()
    }

    @After
    fun restoreDebugTarget() {
        if (::scenario.isInitialized) scenario.close()
        MainActivity.dependenciesOverride = null
        val edit = prefs.edit()
        if (originalTarget == null) edit.remove("target_package")
        else edit.putString("target_package", originalTarget)
        if (originalAssistantAction == null) edit.remove("assistant_action")
        else edit.putString("assistant_action", originalAssistantAction)
        originalHandlerSetupOptOut?.let { edit.putBoolean(handlerSetupOptOutKey, it) }
            ?: edit.remove(handlerSetupOptOutKey)
        assertTrue(edit.commit())
    }

    @Test
    fun launchShowsActionsWithoutLegacyHints() {
        launch()
        assertActions()
        compose.onNode(heading(R.string.nav_actions)).assertIsDisplayed()
        compose.onNode(text(R.string.header_subtitle)).assertDoesNotExist()
        compose.onNode(text(R.string.card_action_hint)).assertDoesNotExist()
        compose.onNode(text(R.string.switch_vibrate)).assertDoesNotExist()
    }

    @Test
    fun tutorialOpensFromActionsAndCloses() {
        launch()

        compose.onNode(hasContentDescription(context.getString(R.string.tutorial_open))).performClick()
        compose.onNode(heading(R.string.tutorial_title)).assertIsDisplayed()
        compose.onNode(text(R.string.tutorial_global_step_1)).assertIsDisplayed()
        compose.onNode(hasContentDescription(context.getString(R.string.btn_close))).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(heading(R.string.tutorial_title)).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(heading(R.string.nav_actions)).assertIsDisplayed()
    }

    @Test
    fun reopenedTutorialStartsFromGlobalFirstPage() {
        launch()

        compose.onNode(hasContentDescription(context.getString(R.string.tutorial_open))).performClick()
        compose.onNodeWithTag("tutorial_pager").performTouchInput { swipeLeft() }
        compose.onNode(text(R.string.tutorial_global_step_2)).assertIsDisplayed()
        compose.onNode(text(R.string.tutorial_tab_chinese)).performClick()
        compose.onNode(text(R.string.tutorial_chinese_step_1)).assertIsDisplayed()
        compose.onNode(hasContentDescription(context.getString(R.string.btn_close))).performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(heading(R.string.tutorial_title)).fetchSemanticsNodes().isEmpty()
        }

        compose.onNode(hasContentDescription(context.getString(R.string.tutorial_open))).performClick()
        compose.onNode(text(R.string.tutorial_global_step_1)).assertIsDisplayed()
        compose.onNode(text(R.string.tutorial_tab_global)).assertIsSelected()
    }

    /** Проверяет карточку основного действия при отсутствии записи в настройках. */
    @Test
    fun missingPrimaryActionIsDisplayedWithoutWritingDefault() {
        assertTrue(prefs.edit().remove("target_package").commit())
        launch()

        val card = text(label = R.string.actions_double_press) and text(label = R.string.action_none_selected)
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodes(card).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(card).assertIsDisplayed()
        assertTrue(!prefs.contains("target_package"))
    }

    @Test
    fun navigatePickReturnAndSeeCommittedAction() {
        assertTrue(prefs.edit().putString("target_package", "special:camera").commit())
        launch()
        openActionPicker()
        compose.onNode(text(R.string.preset_torch)).performClick()
        assertActions()
        compose.waitUntil(5_000) { prefs.getString("target_package", null) == "special:torch" }
        compose.onNode(text(R.string.actions_double_press) and text(R.string.name_torch)).assertIsDisplayed()
        compose.onNode(hasContentDescription(context.getString(R.string.btn_back))).assertDoesNotExist()
        systemBack()
        // Back from the launcher root backgrounds the task on Android 12+, and finishes on older versions.
        compose.waitUntil(5_000) { !scenario.state.isAtLeast(Lifecycle.State.STARTED) }
    }

    @Test
    fun doublePressAppsBackKeepsCurrentActionAndManualDraft() {
        assertTrue(prefs.edit().putString("target_package", "special:camera").commit())
        launch()
        openActionPicker()
        compose.onNode(text(R.string.name_camera)).assertIsSelected()
        compose.onNode(text(R.string.picker_search_hint)).assertDoesNotExist()

        val manual = hasSetTextAction() and text(R.string.picker_manual_package_hint)
        compose.onNode(hasScrollAction()).performScrollToNode(manual)
        compose.onNode(manual).performTextInput("org.example.draft")
        val apps = text(R.string.picker_section_apps) and hasClickAction()
        compose.onNode(hasScrollAction()).performScrollToNode(apps)
        compose.onNode(apps).performClick()
        compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
        clickBack()

        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(manual)
        compose.onNode(manual and hasText("org.example.draft")).assertIsDisplayed()
        assertEquals("special:camera", prefs.getString("target_package", null))
    }

    @Test
    fun doublePressAppPickerRestoresSearchAndSelection() {
        val pkg = "com.android.settings"
        assertTrue(prefs.edit().putString("target_package", pkg).commit())
        launch()
        openActionPicker()
        compose.onNode(text(R.string.picker_section_apps) and hasClickAction()).assertIsSelected()
        val row = searchDoublePressApp(pkg)
        compose.onNode(row).assertIsSelected()

        scenario.recreate()

        compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText(pkg)).assertIsDisplayed()
        compose.waitUntil(5_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(row).assertIsSelected()
    }

    @Test
    fun doublePressAppSelectionReturnsToActionsOnce() {
        assertTrue(prefs.edit().putString("target_package", "special:camera").commit())
        launch()
        openActionPicker()
        val row = searchDoublePressApp("com.android.settings")
        val pick = checkNotNull(compose.onNode(row).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val back = checkNotNull(
            compose.onNode(hasContentDescription(context.getString(R.string.btn_back)))
                .fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )

        compose.runOnIdle { pick(); pick(); back() }

        compose.waitUntil(5_000) { prefs.getString("target_package", null) == "com.android.settings" }
        assertActions()
        compose.onNode(heading(R.string.picker_section_apps)).assertDoesNotExist()
        compose.onNode(heading(R.string.picker_title_main)).assertDoesNotExist()
    }

    @Test
    fun assistantDefaultsToAiNextUpAndExplainsShadeButton() {
        assertTrue(prefs.edit().remove("assistant_action").commit())
        launch()
        openAssistantPicker()

        compose.onNode(text(R.string.assistant_picker_hint)).assertIsDisplayed()
        val systemTile = text(R.string.ai_next_up) and hasClickAction()
        compose.onNode(hasScrollAction()).performScrollToNode(systemTile)
        compose.onNode(systemTile).assertIsSelected()
        assertTrue(!prefs.contains("assistant_action"))
        assertTrue(!assistant.enabled)
    }

    @Test
    fun assistantHistorySelectionEnablesHandlerAndReturns() {
        assertTrue(prefs.edit().remove("assistant_action").commit())
        launch()
        openAssistantPicker()
        val history = text(R.string.name_notification_history) and hasClickAction()
        compose.onNode(hasScrollAction()).performScrollToNode(history)

        compose.onNode(history).performClick()

        assertActions()
        compose.waitUntil(5_000) {
            assistant.enabled && prefs.getString("assistant_action", null) == "special:notification_history"
        }
        val card = text(R.string.ai_next_up) and text(R.string.name_notification_history) and hasClickAction()
        compose.onNode(card).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun assistantAiNextUpDisablesWithoutClearingAction() {
        assistant.enabled = true
        assertTrue(prefs.edit().putString("assistant_action", "special:menu").commit())
        launch()
        openAssistantPicker()
        val systemTile = text(R.string.ai_next_up) and hasClickAction()
        compose.onNode(hasScrollAction()).performScrollToNode(systemTile)

        compose.onNode(systemTile).performClick()

        assertActions()
        compose.waitUntil(5_000) { !assistant.enabled }
        assertEquals("special:menu", prefs.getString("assistant_action", null))
        val card = text(R.string.ai_next_up) and hasClickAction()
        compose.onNode(card).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun assistantAppPickerRestoresSearchAndParent() {
        val pkg = "com.android.settings"
        assertTrue(prefs.edit().remove("assistant_action").commit())
        launch()
        openAssistantPicker()
        val row = searchAssistantApp(pkg)

        scenario.recreate()

        compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText(pkg)).assertIsDisplayed()
        compose.waitUntil(5_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        clickBack()
        compose.onNode(heading(R.string.ai_next_up)).assertIsDisplayed()
        assertTrue(!prefs.contains("assistant_action"))
        assertTrue(!assistant.enabled)
    }

    @Test
    fun assistantAppSelectionReturnsToActionsOnce() {
        val pkg = "com.android.settings"
        assertTrue(prefs.edit().remove("assistant_action").commit())
        launch()
        openAssistantPicker()
        val row = searchAssistantApp(pkg)
        val pick = checkNotNull(compose.onNode(row).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val back = checkNotNull(
            compose.onNode(hasContentDescription(context.getString(R.string.btn_back)))
                .fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )

        compose.runOnIdle { pick(); pick(); back() }

        compose.waitUntil(5_000) { assistant.enabled && prefs.getString("assistant_action", null) == pkg }
        assertActions()
        compose.onNode(heading(R.string.picker_section_apps)).assertDoesNotExist()
        compose.onNode(heading(R.string.ai_next_up)).assertDoesNotExist()
    }

    @Test
    fun assistantShortcutIsNotSelectedWhileDisabledOrEnableFails() {
        val owner = "com.android.settings"
        val label = "Assistant shortcut"
        val gateway = object : ShortcutGateway {
            override fun status() = ShizukuShortcuts.Status.OK
            override fun canRequestPermission() = false
            override suspend fun shortcuts(packageName: String) =
                listOf(ShortcutEntry(packageName, "home", label, ShortcutKind.Dynamic, 0))
        }
        MainActivity.dependenciesOverride = {
            AppDependencies(
                it,
                shortcuts = gateway,
                shortcutControl = FakeShizuku(),
                isSupportedDevice = { true },
                shizukuInstalled = { true },
                assistantHistoryControl = assistant,
            )
        }
        assistant.ignoreToggle = true
        assertTrue(prefs.edit().putString("assistant_action", "shortcut:$owner:home:Assistant+shortcut").commit())
        launch()
        openAssistantPicker()
        val shortcuts = text(R.string.name_shortcuts) and hasClickAction()
        compose.onNode(hasScrollAction()).performScrollToNode(shortcuts)
        compose.onNode(shortcuts).performClick()
        compose.onNode(heading(R.string.shortcut_picker_title)).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and text(R.string.shortcut_picker_search_hint)).performTextInput(owner)
        val ownerRow = hasText(owner) and hasSetTextAction().not()
        compose.waitUntil(5_000) { compose.onAllNodes(ownerRow).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(ownerRow).performClick()
        val row = hasText(label) and hasSetTextAction().not()
        compose.waitUntil(5_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }

        compose.onNode(row and isSelected()).assertDoesNotExist()
        compose.onNode(row).performClick()

        compose.onNode(heading(R.string.shortcut_picker_title)).assertIsDisplayed()
        compose.onNode(row and isSelected()).assertDoesNotExist()
        assertTrue(!assistant.enabled)
    }

    @Test
    fun staleAppsClickCannotNavigateInTheSameTurnAsActionSave() {
        assertTrue(prefs.edit().putString("target_package", "special:camera").commit())
        launch()
        openActionPicker()
        val selectTorch = checkNotNull(
            compose.onNode(text(R.string.name_torch)).fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )
        val openApps = checkNotNull(
            compose.onNode(text(R.string.picker_section_apps) and hasClickAction())
                .fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )

        compose.runOnIdle { selectTorch(); openApps() }

        compose.waitUntil(5_000) { prefs.getString("target_package", null) == "special:torch" }
        assertActions()
        compose.onNode(heading(R.string.picker_section_apps)).assertDoesNotExist()
    }

    @Test
    fun stalePresetClickCannotSaveAfterOpeningApps() {
        assertTrue(prefs.edit().putString("target_package", "special:camera").commit())
        launch()
        openActionPicker()
        val selectTorch = checkNotNull(
            compose.onNode(text(R.string.name_torch)).fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )
        val openApps = checkNotNull(
            compose.onNode(text(R.string.picker_section_apps) and hasClickAction())
                .fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )

        compose.runOnIdle { openApps(); selectTorch() }

        compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
        clickBack()
        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
        assertEquals("special:camera", prefs.getString("target_package", null))
    }

    @Test
    fun manualDoublePressPackageRemainsOnTileScreen() {
        launch()
        openActionPicker()
        val manual = hasSetTextAction() and text(R.string.picker_manual_package_hint)
        compose.onNode(hasScrollAction()).performScrollToNode(manual)
        compose.onNode(manual).performTextInput("  org.example.manual  ")
        compose.onNode(hasScrollAction()).performScrollToNode(text(R.string.picker_manual_confirm))
        compose.onNode(text(R.string.picker_manual_confirm)).performClick()

        compose.waitUntil(5_000) { prefs.getString("target_package", null) == "org.example.manual" }
        assertActions()
    }

    @Test
    fun staleShortcutsClickCannotNavigateInTheSameTurnAsActionSave() {
        assertTrue(prefs.edit().putString("target_package", "special:camera").commit())
        val shizuku = fakeShizuku()
        launch()
        openActionPicker()
        val selectTorch = checkNotNull(
            compose.onNode(text(R.string.preset_torch)).fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )
        compose.onNode(hasScrollAction()).performScrollToNode(text(R.string.name_shortcuts))
        val openShortcuts = checkNotNull(
            compose.onNode(text(R.string.name_shortcuts)).fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )

        // Actual launcher callbacks in one main turn, before Compose sees Saving or the host can pop.
        compose.runOnIdle {
            selectTorch()
            openShortcuts()
        }
        compose.waitUntil(5_000) { prefs.getString("target_package", null) == "special:torch" }
        compose.onNode(heading(R.string.shortcut_picker_title)).assertDoesNotExist()
        assertActions()
        assertTrue(shizuku.requests.isEmpty())
    }

    @Test
    fun settingsDiagnosticsAreReachableWithoutBackStackDuplicates() {
        launch()
        tab(R.string.nav_settings).performClick()
        compose.onNode(heading(R.string.nav_settings)).assertIsDisplayed()
        tab(R.string.nav_diagnostics).performClick()
        compose.onNode(heading(R.string.nav_diagnostics)).assertIsDisplayed()
        tab(R.string.nav_settings).performClick()
        tab(R.string.nav_settings).performClick()
        systemBack()
        assertActions()

        openShortcutPicker()
        systemBack()
        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
        clickBack()
        assertActions()
    }

    @Test
    fun systemPermissionDeliveryNotRepeatedOnActivityRecreation() {
        val shizuku = fakeShizuku()
        launch()
        requestShortcutPermission()
        val code = shizuku.requests.single()
        val application = context.applicationContext as Application
        var deliveriesDuringDestroy = 0
        val callbacks = object : ActivityCallbacks() {
            override fun onActivityDestroyed(activity: Activity) {
                if (activity is MainActivity) {
                    deliveriesDuringDestroy++
                    shizuku.deliver(code, granted = false)
                }
            }
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        try {
            scenario.recreate()
        } finally {
            application.unregisterActivityLifecycleCallbacks(callbacks)
        }
        assertEquals(1, deliveriesDuringDestroy)
        awaitText(R.string.shortcut_permission_denied)
        assertEquals(listOf(code), shizuku.requests)
        assertEquals(0, shizuku.listenerCount)
    }

    @Test
    fun exitedPermissionCodeCannotCompleteNextShortcutRoute() {
        val shizuku = fakeShizuku()
        launch()
        requestShortcutPermission()
        val oldCode = shizuku.requests.single()
        systemBack()
        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
        assertEquals(0, shizuku.listenerCount)
        clickBack()
        assertActions()

        requestShortcutPermission()
        val newCode = shizuku.requests.last()
        assertEquals(2, shizuku.requests.size)
        assertTrue(oldCode != newCode)
        compose.runOnIdle { shizuku.deliver(oldCode, granted = false) }
        compose.onNode(text(R.string.shortcut_permission_waiting)).assertIsDisplayed()
        compose.onNode(text(R.string.shortcut_permission_denied)).assertDoesNotExist()
        compose.runOnIdle {
            shizuku.deliver(newCode, granted = false)
            shizuku.deliver(newCode, granted = true)
        }
        awaitText(R.string.shortcut_permission_denied)
        assertEquals(0, shizuku.listenerCount)
    }

    @Test
    fun rejectedPermissionDispatchReprobesInsteadOfShowingDenial() {
        val shizuku = fakeShizuku().apply { rejectDispatch = true }
        launch()
        openShortcutPicker()
        awaitText(R.string.shortcut_permission_request)
        compose.onNode(text(R.string.shortcut_permission_request)).performClick()
        awaitText(R.string.shortcut_shizuku_unavailable)
        compose.onNode(text(R.string.shortcut_permission_denied)).assertDoesNotExist()
        assertEquals(1, shizuku.requests.size)
        assertEquals(0, shizuku.listenerCount)
    }

    @Test
    fun terminalBackDuringPermissionPrecheckPreventsRealDispatchPathFromSending() {
        val enteredPrecheck = CountDownLatch(1)
        val releasePrecheck = CountDownLatch(1)
        val rationaleChecks = AtomicInteger()
        val sentCodes = CopyOnWriteArrayList<Int>()
        val worker = Executors.newSingleThreadExecutor()
        worker.asCoroutineDispatcher().use { dispatcher ->
            val gateway = AndroidShortcutGateway(
                context, dispatcher,
                checkStatus = { ShizukuShortcuts.Status.PERMISSION_DENIED },
                showRationale = {
                    if (rationaleChecks.incrementAndGet() == 2) {
                        enteredPrecheck.countDown()
                        check(releasePrecheck.await(10, SECONDS))
                    }
                    false
                },
                sendPermissionRequest = { sentCodes += it },
            )
            val shizuku = FakeShizuku(permissionGateway = gateway)
            MainActivity.dependenciesOverride = {
                AppDependencies(it, shortcuts = gateway, shortcutControl = shizuku,
                    isSupportedDevice = { true }, shizukuInstalled = { true })
            }
            try {
                launch()
                requestShortcutPermission()
                assertTrue("Production permission precheck was not entered", enteredPrecheck.await(5, SECONDS))
                systemBack()
                compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
                assertEquals(0, shizuku.listenerCount)
                releasePrecheck.countDown()
                worker.submit {}.get(5, SECONDS)
                assertEquals("The revoked precheck must not invoke the SDK sender", emptyList<Int>(), sentCodes.toList())

                clickBack()
                requestShortcutPermission()
                compose.waitUntil(5_000) { sentCodes.size == 1 }
                assertTrue(sentCodes.single() > 0)
            } finally {
                releasePrecheck.countDown()
            }
        }
    }

    @Test
    fun successfulDispatchWithoutPauseDoesNotBlockTheNextTab() {
        useHandlerProbe(TestHandlerProbe(HandlerStatus.OtherApp("example.other.handler", "Other handler")))
        launch()
        awaitText(R.string.actions_open_handler_details)
        val pauses = AtomicInteger()
        scenario.onActivity { activity ->
            activity.lifecycle.addObserver(LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) pauses.incrementAndGet()
            })
        }

        val intents = captureHandlerDetailsWithoutActivityResult {
            compose.onNode(text(R.string.actions_open_handler_details)).performClick()
            tab(R.string.nav_diagnostics).performClick()
            awaitOtherHandler()
            compose.onNode(text(R.string.btn_appinfo)).performScrollTo().performClick()
            compose.waitForIdle()
        }
        assertEquals(Lifecycle.State.RESUMED, scenario.state)
        assertEquals(0, pauses.get())
        assertEquals(
            listOf("package:example.other.handler", "package:example.other.handler"),
            intents.map(Intent::getDataString),
        )
        compose.onNode(text(R.string.diagnostics_platform_failed)).assertDoesNotExist()
    }

    @Test
    fun completedDispatchReprobesOnceWhenTheActiveRouteActuallyResumes() {
        val probe = TestHandlerProbe(HandlerStatus.OtherApp("example.other.handler", "Other handler"))
        useHandlerProbe(probe)
        launch()
        tab(R.string.nav_diagnostics).performClick()
        awaitOtherHandler()
        val beforeDispatch = probe.calls.get()
        val intents = captureHandlerDetailsWithoutActivityResult {
            compose.onNode(text(R.string.btn_appinfo)).performScrollTo().performClick()
            compose.waitUntil(5_000) { probe.calls.get() > beforeDispatch }
        }
        assertEquals(1, intents.size)
        assertEquals(beforeDispatch + 1, probe.calls.get())
        assertEquals(Lifecycle.State.RESUMED, scenario.state)

        scenario.moveToState(Lifecycle.State.STARTED)
        probe.status = HandlerStatus.NoSpecificHandler
        assertEquals(beforeDispatch + 1, probe.calls.get())
        scenario.moveToState(Lifecycle.State.RESUMED)
        awaitText(R.string.actions_handler_no_specific)
        assertEquals(beforeDispatch + 2, probe.calls.get())
        compose.onNode(text(R.string.diagnostics_platform_failed)).assertDoesNotExist()
    }

    @Test
    fun diagnosticsTestUsesOwnSwipeEntryAndDetailsUseOtherHandlerPackage() {
        val probe = TestHandlerProbe(HandlerStatus.OtherApp("example.other.handler", "Other handler"))
        useHandlerProbe(probe)
        launch()
        tab(R.string.nav_diagnostics).performClick()
        val expectedLabel = awaitOtherHandler()
        val beforeTestAction = probe.calls.get()
        val intents = captureIntents { intent ->
            when (intent.action) {
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS -> throw ActivityNotFoundException("Test surface")
                else -> null
            }
        } doWhile {
            blockWithoutActivityResult(IntentFilter("vivo.intent.action.NFC_BUS_SWINGSPLASH")) {
                compose.onNode(text(R.string.btn_test)).performScrollTo().performClick()
                compose.onNode(expectedLabel).assertIsDisplayed()
                assertEquals(beforeTestAction, probe.calls.get())
            }
            compose.onNode(text(R.string.btn_appinfo)).performScrollTo().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(text(R.string.diagnostics_platform_failed)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        assertEquals(2, intents.size)
        assertEquals(
            ComponentName("com.krayapp.duopress.debug", "com.krayapp.duopress.SwipeEntryActivity"),
            intents[0].component,
        )
        assertEquals("vivo.intent.action.NFC_BUS_SWINGSPLASH", intents[0].action)
        assertEquals("2", intents[0].getStringExtra("lb_from"))
        assertEquals(setOf("lb_from"), intents[0].extras?.keySet())
        assertEquals(null, intents[0].categories)
        assertEquals(null, intents[0].data)
        assertEquals(null, intents[0].`package`)
        assertEquals(0, intents[0].flags)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intents[1].action)
        assertEquals("package:example.other.handler", intents[1].dataString)
    }

    @Test
    fun diagnosticSelfResolutionUsesNeutralStatusAndOpensOwnVariantDetails() {
        useHandlerProbe(TestHandlerProbe(HandlerStatus.ThisApp))
        launch()
        tab(R.string.nav_diagnostics).performClick()
        val status = hasText(context.getString(R.string.actions_handler_current, context.getString(R.string.app_name)))
        compose.waitUntil(5_000) { compose.onAllNodes(status).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(status).assertIsDisplayed()
        compose.onNode(text(R.string.btn_resolve)).assertDoesNotExist()

        val intents = captureHandlerDetailsWithoutActivityResult {
            compose.onNode(text(R.string.btn_appinfo)).performScrollTo().performClick()
        }
        assertEquals("package:com.krayapp.duopress.debug", intents.single().dataString)
    }

    @Test
    fun diagnosticNoSpecificHandlerKeepsResolverAndSeparateOwnVariantDetails() {
        val probe = TestHandlerProbe(HandlerStatus.NoSpecificHandler)
        useHandlerProbe(probe)
        launch()
        tab(R.string.nav_diagnostics).performClick()
        awaitText(R.string.actions_handler_no_specific)
        compose.onNode(text(R.string.btn_resolve)).performScrollTo().assertIsDisplayed()
        val resolverIntents = captureIntents { null } doWhile {
            val filter = IntentFilter("vivo.intent.action.NFC_BUS_SWINGSPLASH").apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            blockWithoutActivityResult(filter) {
                compose.onNode(text(R.string.btn_resolve)).performClick()
                compose.waitForIdle()
            }
        }
        val resolver = resolverIntents.single()
        assertEquals("vivo.intent.action.NFC_BUS_SWINGSPLASH", resolver.action)
        assertEquals(setOf(Intent.CATEGORY_DEFAULT), resolver.categories)
        assertEquals(null, resolver.component)
        assertEquals(null, resolver.`package`)
        assertEquals("2", resolver.getStringExtra("lb_from"))
        awaitText(R.string.actions_handler_no_specific)
        val intents = captureHandlerDetailsWithoutActivityResult {
            compose.onNode(text(R.string.btn_appinfo)).performScrollTo().performClick()
            compose.waitForIdle()
        }
        assertEquals("package:com.krayapp.duopress.debug", intents.single().dataString)
    }

    @Test
    fun diagnosticsConfigureBaseAppSendsItsOwnImplicitIntent() {
        useHandlerProbe(HandlerProbe {
            HandlerRouting(
                wallet = HandlerSnapshot(HandlerStatus.ThisApp, emptyList()),
                baseApp = HandlerSnapshot(HandlerStatus.NoSpecificHandler, emptyList()),
            )
        })
        launch()
        tab(R.string.nav_diagnostics).performClick()
        awaitText(R.string.actions_handler_no_specific)
        compose.onNode(heading(R.string.handler_route_wallet)).assertExists()
        compose.onNode(heading(R.string.handler_route_base_app)).assertExists()

        val baseAppAction = "vivo.intent.action.NFC_BASEAPP_SWIPE_ACTIVITY"
        val intents = captureIntents { null } doWhile {
            val filter = IntentFilter(baseAppAction).apply { addCategory(Intent.CATEGORY_DEFAULT) }
            blockWithoutActivityResult(filter) {
                compose.onNode(text(R.string.btn_resolve)).performScrollTo().performClick()
                compose.waitForIdle()
            }
        }
        val resolver = intents.single()
        assertEquals(baseAppAction, resolver.action)
        assertEquals(setOf(Intent.CATEGORY_DEFAULT), resolver.categories)
        assertEquals(null, resolver.component)
        assertEquals(null, resolver.`package`)
        assertEquals("2", resolver.getStringExtra("lb_from"))
    }

    @Test
    fun handlerScreensExplainHowToVerifyThePhysicalGesture() {
        useHandlerProbe(TestHandlerProbe(HandlerStatus.ThisApp))
        launch()

        compose.onNode(text(R.string.handler_route_hint)).performScrollTo().assertIsDisplayed()
        tab(R.string.nav_diagnostics).performClick()
        compose.onNode(text(R.string.handler_route_hint)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsKeepVibrationAndVpnWithoutAssistantSection() {
        launch()
        tab(R.string.nav_settings).performClick()
        awaitText(R.string.card_vibration_title)
        compose.onNode(text(R.string.card_vpn_title)).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Default assistant") or hasText("Ассистент по умолчанию")).assertDoesNotExist()
    }

    @Test
    fun menuShortcutAfterRotationAddsOnceAndKeepsPrimaryAction() {
        val initialMenu = PrefsHelper.getMenuItemsJson(context)
        try {
            PrefsHelper.setMenuItemsJson(context, "[]")
            val owner = "com.android.settings"
            val gateway = object : ShortcutGateway {
                override fun status() = ShizukuShortcuts.Status.OK
                override fun canRequestPermission() = false
                override suspend fun shortcuts(packageName: String) =
                    listOf(ShortcutEntry(packageName, "home", "Shortcut for menu", ShortcutKind.Dynamic, 0))
            }
            MainActivity.dependenciesOverride = {
                AppDependencies(it, shortcuts = gateway, shortcutControl = FakeShizuku(),
                    isSupportedDevice = { true }, shizukuInstalled = { true })
            }
            launch()
            openMenuEditor()
            val plus = hasContentDescription(context.getString(R.string.editor_add_action))
            compose.onNode(plus).performClick()
            compose.onNode(text(R.string.name_camera)).performClick()
            compose.onNode(plus).performClick()
            compose.onNode(text(R.string.menu_item_added) and text(R.string.name_camera)).assertIsNotEnabled()
            compose.onNode(text(R.string.name_shortcuts)).performClick()
            scenario.recreate()
            compose.onNode(hasSetTextAction()).performTextInput(owner)
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(owner)).fetchSemanticsNodes().any { !it.config.contains(SemanticsActions.SetText) } }
            compose.onNode(hasText(owner) and hasSetTextAction().not()).performClick()
            val pick = checkNotNull(compose.onNode(hasText("Shortcut for menu")).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            val back = checkNotNull(compose.onNode(hasContentDescription(context.getString(R.string.btn_back)))
                .fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            compose.runOnIdle {
                pick()
                pick()
                back()
            }
            compose.onNode(heading(R.string.editor_menu_title)).assertIsDisplayed()
            compose.onNode(text(R.string.picker_section_apps)).assertDoesNotExist()
            compose.onNode(hasText("Shortcut for menu")).assertIsDisplayed()
            assertEquals(originalTarget, prefs.getString("target_package", null))
            val array = org.json.JSONArray(PrefsHelper.getMenuItemsJson(context))
            assertEquals(2, array.length())
            assertEquals("shortcut:$owner:home:Shortcut+for+menu", array.getString(1))
        } finally {
            if (initialMenu == null) prefs.edit().remove("menu_items_json").commit()
            else PrefsHelper.setMenuItemsJson(context, initialMenu)
        }
    }

    @Test
    fun missingShizukuExplainsWhyDoublePressShortcutsCannotOpen() {
        useShizukuInstallation { false }
        launch()
        openActionPicker()
        awaitText(R.string.name_shortcuts)
        awaitShortcutInstallHint()
        val shortcutTile = text(R.string.name_shortcuts)
        val shortcutPixels = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            compose.onNode(shortcutTile).captureToImage().toPixelMap()
        } else null
        val circle = text(R.string.name_circle_to_search)
        compose.onNode(hasScrollAction()).performScrollToNode(circle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && shortcutPixels != null) {
            val circlePixels = compose.onNode(circle).captureToImage().toPixelMap()
            assertEquals(
                shortcutPixels[shortcutPixels.width * 9 / 10, shortcutPixels.height / 2],
                circlePixels[circlePixels.width * 9 / 10, circlePixels.height / 2],
            )
        }
        compose.onNode(circle).performClick()
        awaitText(R.string.shortcut_install_title)
        compose.onNode(text(R.string.shortcut_install_market)).assertIsDisplayed()
        compose.onNode(text(R.string.btn_close)).performClick()
        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()

        val tile = compose.onNode(shortcutTile)
        compose.onNode(hasScrollAction()).performScrollToNode(shortcutTile)
        val click = tile.fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertEquals(context.getString(R.string.shortcut_install_explain), click.label)
        compose.runOnIdle { checkNotNull(click.action).invoke() }

        awaitText(R.string.shortcut_install_title)
        compose.onNode(text(R.string.shortcut_install_market)).assertIsDisplayed()
        compose.onNode(heading(R.string.shortcut_picker_title)).assertDoesNotExist()
        compose.onNode(text(R.string.btn_close)).performClick()
        compose.onNode(text(R.string.shortcut_install_title)).assertDoesNotExist()
        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
    }

    @Test
    fun circleToSearchRequiresShizukuAccessAndPreservesSavedAssignment() {
        val status = AtomicReference(ShizukuShortcuts.Status.PERMISSION_DENIED)
        val gateway = object : ShortcutGateway {
            override fun status() = status.get()
            override suspend fun shortcuts(packageName: String) = emptyList<ShortcutEntry>()
        }
        MainActivity.dependenciesOverride = {
            AppDependencies(it, shortcuts = gateway, isSupportedDevice = { true }, shizukuInstalled = { true })
        }
        assertTrue(prefs.edit().putString("target_package", "special:circle_to_search").commit())
        launch()
        openActionPicker()

        val circle = text(R.string.name_circle_to_search)
        compose.onNode(hasScrollAction()).performScrollToNode(circle)
        val unavailableCircle = circle and shortcutInstallHint()
        compose.waitUntil(5_000) {
            compose.onAllNodes(unavailableCircle).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(unavailableCircle).assertIsSelected().performClick()
        awaitText(R.string.shortcut_install_required)
        compose.onNode(text(R.string.circle_open_shortcuts)).performClick()
        compose.onNode(heading(R.string.shortcut_picker_title)).assertIsDisplayed()
        clickBack()
        assertEquals("special:circle_to_search", prefs.getString("target_package", null))
        compose.onNode(text(R.string.name_camera) and isEnabled()).assertIsDisplayed()

        scenario.moveToState(Lifecycle.State.STARTED)
        status.set(ShizukuShortcuts.Status.OK)
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) {
            compose.onAllNodes(circle and isEnabled() and shortcutInstallHint().not()).fetchSemanticsNodes().isNotEmpty()
        }

        scenario.moveToState(Lifecycle.State.STARTED)
        status.set(ShizukuShortcuts.Status.UNAVAILABLE)
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) {
            compose.onAllNodes(unavailableCircle).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(circle).assertIsSelected()
        assertEquals("special:circle_to_search", prefs.getString("target_package", null))
    }

    @Test
    fun menuEditorAddsCircleToSearchOnlyAfterShizukuAccessIsAvailable() {
        val initialMenu = prefs.getString("menu_items_json", null)
        try {
            assertTrue(prefs.edit().putString("menu_items_json", "[]").commit())
            val status = AtomicReference(ShizukuShortcuts.Status.PERMISSION_DENIED)
            val gateway = object : ShortcutGateway {
                override fun status() = status.get()
                override suspend fun shortcuts(packageName: String) = emptyList<ShortcutEntry>()
            }
            MainActivity.dependenciesOverride = {
                AppDependencies(it, shortcuts = gateway, isSupportedDevice = { true }, shizukuInstalled = { true })
            }
            launch()
            openMenuEditor()
            compose.onNode(hasContentDescription(context.getString(R.string.editor_add_action))).performClick()
            val circle = text(R.string.name_circle_to_search)
            compose.onNode(circle).performClick()
            awaitText(R.string.shortcut_install_required)
            compose.onNode(text(R.string.btn_close)).performClick()
            assertEquals("[]", prefs.getString("menu_items_json", null))

            scenario.moveToState(Lifecycle.State.STARTED)
            status.set(ShizukuShortcuts.Status.OK)
            scenario.moveToState(Lifecycle.State.RESUMED)
            val enabledCircle = circle and isEnabled() and hasClickAction() and shortcutInstallHint().not()
            compose.waitUntil(5_000) { compose.onAllNodes(enabledCircle).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(enabledCircle).performClick()
            compose.waitUntil(5_000) {
                prefs.getString("menu_items_json", null) == """["special:circle_to_search"]"""
            }
        } finally {
            assertTrue(prefs.edit().putString("menu_items_json", initialMenu).commit())
        }
    }

    @Test
    fun circleToSearchAlreadyInDefaultMenuStillExplainsMissingShizuku() {
        val initialMenu = prefs.getString("menu_items_json", null)
        try {
            assertTrue(prefs.edit().remove("menu_items_json").commit())
            val installed = AtomicBoolean(false)
            val gateway = object : ShortcutGateway {
                override fun status() = ShizukuShortcuts.Status.OK
                override suspend fun shortcuts(packageName: String) = emptyList<ShortcutEntry>()
            }
            MainActivity.dependenciesOverride = {
                AppDependencies(it, shortcuts = gateway, isSupportedDevice = { true }, shizukuInstalled = installed::get)
            }
            launch()
            openMenuEditor()
            compose.onNode(hasContentDescription(context.getString(R.string.editor_add_action))).performClick()
            val addedCircle = text(R.string.name_circle_to_search) and text(R.string.menu_item_added)
            compose.onNode(addedCircle).performClick()
            awaitText(R.string.shortcut_install_title)
            compose.onNode(text(R.string.btn_close)).performClick()

            scenario.moveToState(Lifecycle.State.STARTED)
            installed.set(true)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitUntil(5_000) {
                compose.onAllNodes(addedCircle and shortcutInstallHint().not()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(addedCircle).assertIsNotEnabled()
            assertTrue(!prefs.contains("menu_items_json"))
        } finally {
            assertTrue(prefs.edit().putString("menu_items_json", initialMenu).commit())
        }
    }

    @Test
    fun missingShizukuKeepsMenuGridAfterClosingExplanation() {
        val initialMenu = PrefsHelper.getMenuItemsJson(context)
        try {
            PrefsHelper.setMenuItemsJson(context, "[]")
            useShizukuInstallation { false }
            launch()
            openMenuEditor()
            compose.onNode(hasContentDescription(context.getString(R.string.editor_add_action))).performClick()
            awaitText(R.string.name_shortcuts)
            compose.onNode(text(R.string.name_shortcuts)).performClick()

            awaitText(R.string.shortcut_install_title)
            compose.onNode(text(R.string.shortcut_install_market)).assertIsDisplayed()
            compose.onNode(heading(R.string.shortcut_picker_title)).assertDoesNotExist()
            compose.onNode(text(R.string.btn_close)).performClick()
            compose.onNode(text(R.string.picker_section_apps)).assertIsDisplayed()
            compose.onNode(text(R.string.shortcut_install_title)).assertDoesNotExist()
            assertEquals("[]", PrefsHelper.getMenuItemsJson(context))
        } finally {
            PrefsHelper.setMenuItemsJson(context, initialMenu)
        }
    }

    @Test
    fun installedShizukuPreservesExistingAccessFlow() {
        val gateway = object : ShortcutGateway {
            override fun status() = ShizukuShortcuts.Status.UNAVAILABLE
            override suspend fun shortcuts(packageName: String) = emptyList<ShortcutEntry>()
        }
        MainActivity.dependenciesOverride = {
            AppDependencies(it, shortcuts = gateway, isSupportedDevice = { true }, shizukuInstalled = { true })
        }
        launch()
        openShortcutPicker()
        awaitText(R.string.shortcut_shizuku_unavailable)
        compose.onNode(text(R.string.shortcut_install_title)).assertDoesNotExist()
    }

    @Test
    fun returningToAppRefreshesShizukuPresence() {
        val installed = AtomicBoolean(false)
        useShizukuInstallation(installed::get)
        launch()
        openActionPicker()
        awaitShortcutInstallHint()
        compose.onNode(text(R.string.name_shortcuts)).performClick()
        awaitText(R.string.shortcut_install_title)

        scenario.moveToState(Lifecycle.State.STARTED)
        installed.set(true)
        scenario.moveToState(Lifecycle.State.RESUMED)

        val availableTile = text(R.string.name_shortcuts) and isEnabled() and shortcutInstallHint().not()
        compose.waitUntil(5_000) {
            compose.onAllNodes(availableTile).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(text(R.string.shortcut_install_title)).fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(availableTile).performClick()
        compose.onNode(heading(R.string.shortcut_picker_title)).assertIsDisplayed()
    }

    @Test
    fun shizukuPackageChangesRefreshShortcutsWithoutLeavingApp() {
        val installed = AtomicBoolean(false)
        val packageRevision = MutableStateFlow(0)
        MainActivity.dependenciesOverride = {
            AppDependencies(
                it,
                isSupportedDevice = { true },
                shizukuInstalled = installed::get,
                shizukuPackageChecks = packageRevision.map { Unit },
            )
        }
        launch()
        openActionPicker()
        awaitShortcutInstallHint()

        installed.set(true)
        packageRevision.value++
        val availableTile = text(R.string.name_shortcuts) and isEnabled() and shortcutInstallHint().not()
        compose.waitUntil(5_000) { compose.onAllNodes(availableTile).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(availableTile).assertIsDisplayed()

        installed.set(false)
        packageRevision.value++
        awaitShortcutInstallHint()
        compose.onNode(text(R.string.name_shortcuts)).performClick()
        awaitText(R.string.shortcut_install_title)
        assertEquals(Lifecycle.State.RESUMED, scenario.state)
    }

    @Test
    fun choosingStoreFromExplanationAttemptsBothLinksIfUnavailable() {
        useShizukuInstallation { false }
        launch()
        openActionPicker()
        awaitShortcutInstallHint()
        compose.onNode(text(R.string.name_shortcuts)).performClick()

        val intents = captureIntents { throw ActivityNotFoundException("No store or browser") } doWhile {
            compose.onNode(text(R.string.shortcut_install_market)).performClick()
            awaitText(R.string.shortcut_install_market_failed)
        }
        assertEquals(
            listOf(
                "market://details?id=moe.shizuku.privileged.api",
                "https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api",
            ),
            intents.map(Intent::getDataString),
        )
        compose.onNode(text(R.string.btn_close)).performClick()
        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
    }

    @Test
    fun reorderedMenuIsWrittenOnLeavingEditor() {
        val initial = prefs.getString("menu_items_json", null)
        val before = """["special:torch","special:camera"]"""
        try {
            PrefsHelper.setMenuItemsJson(context, before)
            launch()
            openMenuEditor()
            val actions = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
            val moveUp = actions[1].fetchSemanticsNode().config[SemanticsActions.CustomActions].first()
            compose.runOnIdle { moveUp.action() }
            scenario.recreate()
            compose.onNode(hasContentDescription(context.getString(R.string.editor_add_action))).performClick()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.onNode(heading(R.string.editor_menu_title)).assertIsDisplayed()
            assertEquals(before, PrefsHelper.getMenuItemsJson(context))
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertActions()
            assertEquals("""["special:camera","special:torch"]""", PrefsHelper.getMenuItemsJson(context))
        } finally {
            if (initial == null) prefs.edit().remove("menu_items_json").commit()
            else PrefsHelper.setMenuItemsJson(context, initial)
        }
    }

    @Test
    fun editorBackFirstClosesEmbeddedPickerAndPreviewOpensRealMenu() {
        launch()
        openMenuEditor()
        compose.onNode(heading(R.string.editor_menu_title)).assertIsDisplayed()
        compose.onNode(hasContentDescription(context.getString(R.string.editor_add_action))).performClick()
        compose.onNode(text(R.string.picker_section_apps)).performClick()
        compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNode(text(R.string.name_shortcuts)).performClick()
        compose.onNode(heading(R.string.shortcut_picker_title)).assertIsDisplayed()
        clickBack()
        compose.onNode(text(R.string.picker_section_apps)).assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNode(heading(R.string.editor_menu_title)).assertIsDisplayed()

        val intents = captureIntents { null } doWhile {
            compose.onNode(hasContentDescription(context.getString(R.string.btn_menu_preview))).performClick()
            awaitText(R.string.menu_subtitle)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5_000) { scenario.state == Lifecycle.State.RESUMED }
        }
        val launch = intents.single()
        assertEquals(ComponentName("com.krayapp.duopress.debug", "com.krayapp.duopress.MenuActivity"), launch.component)
        assertEquals(Intent.FLAG_ACTIVITY_NO_ANIMATION, launch.flags)
        compose.onNode(heading(R.string.editor_menu_title)).assertIsDisplayed()
        clickBack()
        assertActions()
    }

    @Test
    fun menuAppPickerRestoresAndAddsOnlyOneApplication() {
        val initial = PrefsHelper.getMenuItemsJson(context)
        val pkg = "com.android.settings"
        try {
            PrefsHelper.setMenuItemsJson(context, "[]")
            launch()
            openMenuEditor()
            val plus = hasContentDescription(context.getString(R.string.editor_add_action))
            compose.onNode(plus).performClick()
            compose.onNode(text(R.string.picker_section_apps)).performClick()
            clickBack()
            compose.onNode(text(R.string.name_shortcuts)).assertIsDisplayed()
            compose.onNode(text(R.string.picker_section_apps)).performClick()
            scenario.recreate()
            compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
            compose.onNode(hasSetTextAction()).performTextInput(pkg)
            val row = hasText(pkg) and hasSetTextAction().not()
            compose.waitUntil(5_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
            val pick = checkNotNull(compose.onNode(row).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            val back = checkNotNull(compose.onNode(hasContentDescription(context.getString(R.string.btn_back)))
                .fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            compose.runOnIdle { pick(); pick(); back() }
            compose.onNode(heading(R.string.editor_menu_title)).assertIsDisplayed()
            compose.onNode(plus).assertIsDisplayed()
            compose.onNode(text(R.string.name_shortcuts)).assertDoesNotExist()
            assertEquals("""["app:$pkg"]""", PrefsHelper.getMenuItemsJson(context))
            assertEquals(originalTarget, prefs.getString("target_package", null))
        } finally {
            PrefsHelper.setMenuItemsJson(context, initial)
        }
    }

    private fun useHandlerProbe(probe: HandlerProbe) {
        MainActivity.dependenciesOverride = { AppDependencies(it, handlerProbe = probe, isSupportedDevice = { true }) }
    }

    private fun useShizukuInstallation(probe: suspend () -> Boolean) {
        MainActivity.dependenciesOverride = {
            AppDependencies(it, isSupportedDevice = { true }, shizukuInstalled = probe)
        }
    }

    private fun shortcutInstallHint() = SemanticsMatcher.expectValue(
        SemanticsProperties.StateDescription, context.getString(R.string.shortcut_install_required),
    )

    private fun awaitShortcutInstallHint() {
        val tile = text(R.string.name_shortcuts) and shortcutInstallHint()
        compose.waitUntil(5_000) { compose.onAllNodes(tile).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun awaitOtherHandler(): SemanticsMatcher {
        val label = hasText(context.getString(R.string.actions_handler_current, "Other handler"))
        compose.waitUntil(5_000) { compose.onAllNodes(label).fetchSemanticsNodes().isNotEmpty() }
        return label
    }

    private fun captureHandlerDetailsWithoutActivityResult(block: () -> Unit): List<Intent> =
        captureIntents { null } doWhile {
            val filter = IntentFilter(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { addDataScheme("package") }
            blockWithoutActivityResult(filter, block)
        }

    private fun blockWithoutActivityResult(filter: IntentFilter, block: () -> Unit) {
        // Returning a canned ActivityResult can cause a synthetic pause/resume even without a launch.
        val blocker = instrumentation.addMonitor(filter, null, true)
        try {
            block()
        } finally {
            instrumentation.removeMonitor(blocker)
        }
    }

    private fun scrollEditorTo(@StringRes label: Int) {
        compose.onNode(hasScrollAction()).performScrollToNode(text(label))
    }

    private fun captureIntents(intercept: (Intent) -> Instrumentation.ActivityResult?): CapturedIntents =
        CapturedIntents(intercept)

    private inner class CapturedIntents(
        private val intercept: (Intent) -> Instrumentation.ActivityResult?,
    ) {
        infix fun doWhile(block: () -> Unit): List<Intent> {
            val intents = CopyOnWriteArrayList<Intent>()
            val monitor = object : Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                    intents += Intent(intent)
                    return intercept(intent)
                }
            }
            instrumentation.addMonitor(monitor)
            try {
                block()
            } finally {
                instrumentation.removeMonitor(monitor)
            }
            return intents.toList()
        }
    }

    private fun fakeShizuku() = FakeShizuku().also { fake ->
        MainActivity.dependenciesOverride = {
            AppDependencies(it, shortcuts = fake, shortcutControl = fake,
                isSupportedDevice = { true }, shizukuInstalled = { true })
        }
    }

    private fun requestShortcutPermission() {
        openShortcutPicker()
        awaitText(R.string.shortcut_permission_request)
        compose.onNode(text(R.string.shortcut_permission_request)).performClick()
        awaitText(R.string.shortcut_permission_waiting)
    }

    private fun awaitText(@StringRes label: Int) {
        compose.waitUntil(5_000) { compose.onAllNodes(text(label)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(text(label)).assertIsDisplayed()
    }

    private fun launch() {
        if (MainActivity.dependenciesOverride == null) {
            MainActivity.dependenciesOverride = {
                AppDependencies(
                    it,
                    isSupportedDevice = { true },
                    shizukuInstalled = { true },
                    assistantHistoryControl = assistant,
                )
            }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun openActionPicker() {
        compose.onNode(text(R.string.actions_double_press)).performClick()
        compose.onNode(heading(R.string.picker_title_main)).assertIsDisplayed()
    }

    private fun openAssistantPicker() {
        val card = text(R.string.ai_next_up) and hasClickAction()
        compose.onNode(card).performScrollTo().performClick()
        compose.onNode(heading(R.string.ai_next_up)).assertIsDisplayed()
    }

    private fun openMenuEditor() {
        val menuCard = text(R.string.card_menu_title) and text(R.string.actions_double_press).not()
        compose.onNode(menuCard).performScrollTo().performClick()
    }

    private fun searchDoublePressApp(packageName: String): SemanticsMatcher {
        compose.onNode(text(R.string.picker_section_apps) and hasClickAction()).performClick()
        compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and text(R.string.picker_search_hint)).performTextInput(packageName)
        val row = hasText(packageName) and hasSetTextAction().not()
        compose.waitUntil(5_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        return row
    }

    private fun searchAssistantApp(packageName: String): SemanticsMatcher {
        val apps = text(R.string.picker_section_apps) and hasClickAction()
        compose.onNode(hasScrollAction()).performScrollToNode(apps)
        compose.onNode(apps).performClick()
        compose.onNode(heading(R.string.picker_section_apps)).assertIsDisplayed()
        compose.onNode(hasSetTextAction() and text(R.string.picker_search_hint)).performTextInput(packageName)
        val row = hasText(packageName) and hasSetTextAction().not()
        compose.waitUntil(5_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        return row
    }

    private fun openShortcutPicker() {
        openActionPicker()
        compose.onNode(hasScrollAction()).performScrollToNode(text(R.string.name_shortcuts))
        compose.onNode(text(R.string.name_shortcuts)).performClick()
        compose.onNode(heading(R.string.shortcut_picker_title)).assertIsDisplayed()
    }

    private fun clickBack() {
        compose.onNode(hasContentDescription(context.getString(R.string.btn_back))).performClick()
    }

    @Suppress("DEPRECATION")
    private fun systemBack() {
        compose.waitForIdle()
        scenario.onActivity { it.onBackPressed() }
    }

    private fun assertActions() {
        tab(R.string.nav_actions).assertIsSelected()
        compose.onNode(text(R.string.actions_double_press)).assertIsDisplayed()
    }

    private fun tab(@StringRes label: Int) = compose.onNode(isSelectable() and text(label))

    private fun text(@StringRes label: Int) = hasText(context.getString(label))

    private fun heading(@StringRes label: Int) =
        text(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
}

private class FakeAssistantControl : AssistantHistoryControl {
    @Volatile var enabled = false
    var ignoreToggle = false

    override fun isEnabled(): Boolean = enabled

    override fun setEnabled(enabled: Boolean): Boolean {
        if (!ignoreToggle) this.enabled = enabled
        return this.enabled
    }
}

private class TestHandlerProbe(@Volatile var status: HandlerStatus) : HandlerProbe {
    val calls = AtomicInteger()

    override fun inspect(): HandlerRouting {
        calls.incrementAndGet()
        return HandlerRouting(HandlerSnapshot(status, emptyList()))
    }
}

private class FakeShizuku(private val permissionGateway: AndroidShortcutGateway? = null) : ShortcutGateway, ShortcutControl {
    private val listeners = mutableSetOf<(Int, Boolean) -> Unit>()
    private val requestCodes = mutableListOf<Int>()
    val requests: List<Int> get() = requestCodes.toList()
    val listenerCount: Int get() = listeners.size
    var rejectDispatch = false
    @Volatile private var probeStatus = ShizukuShortcuts.Status.PERMISSION_DENIED

    override fun status() = probeStatus
    override fun canRequestPermission() = true
    override suspend fun shortcuts(packageName: String) = emptyList<ShortcutEntry>()
    override suspend fun managerIntent(): Intent? = null

    override suspend fun requestPermission(requestCode: Int, sendGate: PermissionSendGate): ShortcutPermissionStart {
        requestCodes += requestCode
        if (permissionGateway != null) return permissionGateway.requestPermission(requestCode, sendGate)
        if (rejectDispatch) {
            probeStatus = ShizukuShortcuts.Status.UNAVAILABLE
            return ShortcutPermissionStart.Rejected
        }
        return ShortcutPermissionStart.WaitingForResult
    }

    override fun listen(onResult: (Int, Boolean) -> Unit): AutoCloseable {
        listeners += onResult
        return AutoCloseable { listeners -= onResult }
    }

    fun deliver(code: Int, granted: Boolean) {
        listeners.toList().forEach { it(code, granted) }
    }
}

private open class ActivityCallbacks : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
