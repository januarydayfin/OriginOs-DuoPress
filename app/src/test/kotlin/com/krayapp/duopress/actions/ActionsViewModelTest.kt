package com.krayapp.duopress.actions

import androidx.lifecycle.viewModelScope
import com.krayapp.duopress.platform.AssistantHistoryControl
import com.krayapp.duopress.data.SettingsChange
import com.krayapp.duopress.data.SettingsRepository
import com.krayapp.duopress.data.SettingsSnapshot
import com.krayapp.duopress.platform.HandlerCandidate
import com.krayapp.duopress.platform.HandlerProbe
import com.krayapp.duopress.platform.HandlerRouting
import com.krayapp.duopress.platform.HandlerSnapshot
import com.krayapp.duopress.platform.HandlerStatus
import com.krayapp.duopress.platform.PlatformCommand
import com.krayapp.duopress.platform.SwipeRoute
import com.krayapp.duopress.platform.classifyHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
class ActionsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = FakeSettings()
    private val assistant = FakeAssistantHistoryControl()
    private val models = mutableListOf<ActionsViewModel>()
    private val resolveWallet = ActionsIntent.ResolveHandler(SwipeRoute.Wallet)

    @Before
    fun setMain() = Dispatchers.setMain(dispatcher)

    @After
    fun resetMain() {
        models.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    @Test
    fun initialStateDoesNotWarn() = runTest {
        val model = model(HandlerStatus.Unavailable)
        assertEquals(HandlerStatus.Loading, model.state.value.handler.wallet.status)
        assertNull(model.state.value.settings)
        model.onIntent(resolveWallet)
        assertNull(model.state.value.platformRequest)
        runCurrent()
        assertEquals(HandlerStatus.Unavailable, model.state.value.handler.wallet.status)
        model.onIntent(resolveWallet)
        assertNull(model.state.value.platformRequest)
    }

    @Test
    fun toggleReadsActualComponentState() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        assertEquals(false, model.state.value.assistantHistoryEnabled)

        model.onIntent(ActionsIntent.ToggleAssistantHistory)
        runCurrent()
        assertTrue(assistant.enabled)
        assertEquals(true, model.state.value.assistantHistoryEnabled)
        assertFalse(model.state.value.assistantHistoryToggleFailed)

        model.onIntent(ActionsIntent.ToggleAssistantHistory)
        runCurrent()
        assertFalse(assistant.enabled)
        assertEquals(false, model.state.value.assistantHistoryEnabled)
    }

    @Test
    fun resumeRefreshesExternallyChangedState() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        assistant.enabled = true
        model.onIntent(ActionsIntent.RefreshHandler)
        runCurrent()
        assertEquals(true, model.state.value.assistantHistoryEnabled)
    }

    @Test
    fun toggleFailurePreservesDisplayedActualState() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        assistant.failToggle = true
        model.onIntent(ActionsIntent.ToggleAssistantHistory)
        runCurrent()
        assertEquals(false, model.state.value.assistantHistoryEnabled)
        assertTrue(model.state.value.assistantHistoryToggleFailed)
    }

    @Test
    fun unchangedComponentAfterToggleReportsFailure() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        assistant.ignoreToggle = true
        model.onIntent(ActionsIntent.ToggleAssistantHistory)
        runCurrent()
        assertEquals(false, model.state.value.assistantHistoryEnabled)
        assertTrue(model.state.value.assistantHistoryToggleFailed)
    }

    @Test
    fun staleRefreshCannotOverwriteCompletedToggle() {
        val executor = Executors.newFixedThreadPool(2)
        val ioDispatcher = executor.asCoroutineDispatcher()
        val readStarted = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val blockNextRead = AtomicBoolean(false)
        try {
            val model = ActionsViewModel(
                repository,
                HandlerProbe { HandlerRouting(HandlerSnapshot(HandlerStatus.ThisApp, emptyList())) },
                dispatcher = ioDispatcher,
                assistantHistoryControl = assistant,
            ).also(models::add)
            awaitState("initial component read") { model.state.value.assistantHistoryEnabled == false }
            assistant.readOverride = {
                val oldValue = assistant.enabled
                if (blockNextRead.getAndSet(false)) {
                    readStarted.countDown()
                    check(releaseRead.await(5, TimeUnit.SECONDS))
                }
                oldValue
            }
            blockNextRead.set(true)
            model.onIntent(ActionsIntent.RefreshHandler)
            awaitState("stale read entered") { readStarted.count == 0L }

            model.onIntent(ActionsIntent.ToggleAssistantHistory)
            awaitState("toggle applied") {
                model.state.value.assistantHistoryEnabled == true && !model.state.value.assistantToggleBusy
            }
            releaseRead.countDown()
            awaitState("stale refresh completed") { !model.state.value.handlerRefreshing }
            assertTrue(assistant.enabled)
            assertEquals(true, model.state.value.assistantHistoryEnabled)
        } finally {
            releaseRead.countDown()
            ioDispatcher.close()
        }
    }

    private fun awaitState(reason: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            dispatcher.scheduler.runCurrent()
            if (condition()) return
            Thread.sleep(1)
        }
        error("Timed out waiting for $reason")
    }

    @Test
    fun singleResolvedSelfRequiresNoSetup() = runTest {
        val self = HandlerCandidate("com.krayapp.duopress.debug", "DuoPress")
        val probe = HandlerProbe { HandlerRouting(classifyHandler(self.packageName, self, listOf(self))) }
        val model = model(probe)
        runCurrent()

        assertEquals(HandlerStatus.ThisApp, model.state.value.handler.wallet.status)
        model.onIntent(resolveWallet)
        model.onIntent(ActionsIntent.OpenHandlerDetails(self.packageName))
        assertNull(model.state.value.platformRequest)
    }

    @Test
    fun otherHandlerRequestsAppDetailsNotImplicitLaunch() = runTest {
        val release = HandlerCandidate("com.krayapp.duopress", "Other installation")
        val probe = HandlerProbe {
            HandlerRouting(classifyHandler("com.krayapp.duopress.debug", release, listOf(release)))
        }
        val model = model(probe)
        runCurrent()
        assertEquals(
            HandlerStatus.OtherApp(release.packageName, release.label),
            model.state.value.handler.wallet.status,
        )

        model.onIntent(resolveWallet)
        model.onIntent(ActionsIntent.OpenHandlerDetails("not.the.current.handler"))
        assertNull(model.state.value.platformRequest)
        model.onIntent(ActionsIntent.OpenHandlerDetails(release.packageName))
        assertEquals(
            PlatformCommand.OpenAppDetails(release.packageName),
            model.state.value.platformRequest?.command,
        )
    }

    @Test
    fun noSpecificHandlerRequestsSystemResolution() = runTest {
        val self = HandlerCandidate("com.krayapp.duopress.debug", "DuoPress")
        val other = HandlerCandidate("org.example.wallet", "Wallet")
        val system = HandlerCandidate("android", "System resolver")
        val probe = HandlerProbe {
            HandlerRouting(classifyHandler(self.packageName, system, listOf(self, other, system)))
        }
        val model = model(probe)
        runCurrent()
        assertEquals(HandlerStatus.NoSpecificHandler, model.state.value.handler.wallet.status)
        assertEquals(listOf(self, other), model.state.value.handler.wallet.candidates)

        model.onIntent(resolveWallet)
        assertEquals(PlatformCommand.ResolveHandler(SwipeRoute.Wallet), model.state.first().platformRequest?.command)
    }

    @Test
    fun chooserRequestUsesOnlyTheSelectedRouteStatus() = runTest {
        val model = model(HandlerProbe {
            HandlerRouting(
                wallet = HandlerSnapshot(HandlerStatus.ThisApp, emptyList()),
                baseApp = HandlerSnapshot(HandlerStatus.NoSpecificHandler, emptyList()),
            )
        })
        runCurrent()

        model.onIntent(resolveWallet)
        assertNull(model.state.value.platformRequest)
        model.onIntent(ActionsIntent.ResolveHandler(SwipeRoute.BaseApp))
        assertEquals(PlatformCommand.ResolveHandler(SwipeRoute.BaseApp), model.state.value.platformRequest?.command)
    }

    @Test
    fun emptyOrSystemOnlyHandlersAreUnavailable() {
        val resolver = HandlerCandidate("com.vendor.resolver", "System resolver")
        assertEquals(
            HandlerStatus.Unavailable,
            classifyHandler("com.krayapp.duopress", resolver, listOf(resolver)).status,
        )
        assertEquals(
            HandlerStatus.Unavailable,
            classifyHandler("com.krayapp.duopress", null, emptyList()).status,
        )
    }

    @Test
    fun lockscreenOffRetainsSelectedCamera() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        model.onIntent(ActionsIntent.SelectLockscreenAction("special:camera"))
        runCurrent()
        model.onIntent(ActionsIntent.ToggleLockscreen)
        runCurrent()
        assertFalse(model.state.value.settings!!.lockscreenEnabled)
        assertEquals("special:camera", model.state.value.settings!!.lockscreenActionId)

        model.onIntent(ActionsIntent.ToggleLockscreen)
        runCurrent()
        assertTrue(model.state.value.settings!!.lockscreenEnabled)
        assertEquals("special:camera", model.state.value.settings!!.lockscreenActionId)
    }

    @Test
    fun twoLockscreenTapsBeforePublicationInvertThePersistedValueTwice() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        model.onIntent(ActionsIntent.SelectLockscreenAction("special:camera"))
        runCurrent()
        repository.holdPublication = true
        repeat(2) { model.onIntent(ActionsIntent.ToggleLockscreen) }
        runCurrent()

        assertEquals(listOf(false, true), repository.lockscreenWrites)
        assertTrue(repository.snapshot().lockscreenEnabled)
        assertTrue(model.state.value.settings!!.lockscreenEnabled)
        assertEquals("special:camera", repository.snapshot().lockscreenActionId)
    }

    @Test
    fun lockscreenRejectsActionOutsideTorchAndCamera() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        model.onIntent(ActionsIntent.SelectLockscreenAction("special:vpn"))
        runCurrent()
        assertEquals("special:torch", model.state.value.settings!!.lockscreenActionId)
    }

    @Test
    fun resolvesLabelsAgainWhenSavedTargetChanges() = runTest {
        val model = model(HandlerStatus.ThisApp)
        runCurrent()
        assertEquals("Mir Pay label", model.state.value.targetLabel)
        repository.saved.value = repository.saved.value.copy(targetId = "com.missing.app")
        runCurrent()
        assertEquals("com.missing.app", model.state.value.targetLabel)
    }

    @Test
    fun requestAcknowledgementIsOneShotAndIdsAreUniqueAcrossModels() = runTest {
        val first = model(HandlerStatus.NoSpecificHandler)
        val second = model(HandlerStatus.NoSpecificHandler)
        runCurrent()
        first.onIntent(resolveWallet)
        val request = first.state.first().platformRequest!!
        first.onIntent(resolveWallet)
        assertEquals(request, first.state.first().platformRequest)
        second.onIntent(resolveWallet)
        val otherId = second.state.value.platformRequest!!.id

        assertNotEquals(request.id, otherId)
        assertFalse(second.acknowledgePlatformRequest(request.id))
        assertTrue(first.acknowledgePlatformRequest(request.id))
        assertFalse(first.acknowledgePlatformRequest(request.id))
        first.onIntent(resolveWallet)
        assertNull(first.state.first().platformRequest)
        assertEquals(otherId, second.state.value.platformRequest?.id)
    }

    @Test
    fun platformResultMustMatchClaimAndSuccessfulResultRefreshesHandler() = runTest {
        var status: HandlerStatus = HandlerStatus.NoSpecificHandler
        val model = model(HandlerProbe { HandlerRouting(HandlerSnapshot(status, emptyList())) })
        runCurrent()
        model.onIntent(resolveWallet)
        val original = model.state.value.platformRequest!!
        model.onPlatformResult(original.id, launched = false)
        assertFalse(model.state.value.platformLaunchFailed)
        assertTrue(model.acknowledgePlatformRequest(original.id))
        model.onPlatformResult(original.id, launched = false)
        assertTrue(model.state.value.platformLaunchFailed)

        model.onIntent(resolveWallet)
        val retry = model.state.value.platformRequest!!
        assertTrue(model.acknowledgePlatformRequest(retry.id))
        model.onPlatformResult(original.id, launched = false)
        assertFalse(model.state.value.platformLaunchFailed)
        status = HandlerStatus.ThisApp
        model.onPlatformResult(retry.id, launched = true)
        runCurrent()
        assertEquals(HandlerStatus.ThisApp, model.state.value.handler.wallet.status)
    }

    @Test
    fun resumeInvalidatesQueuedResolutionBeforeProbeCompletes() = runTest {
        val other = HandlerStatus.OtherApp("org.example.wallet", "Wallet")
        var status: HandlerStatus = HandlerStatus.NoSpecificHandler
        val model = model(HandlerProbe { HandlerRouting(HandlerSnapshot(status, emptyList())) })
        runCurrent()
        model.onIntent(resolveWallet)
        val oldRequest = model.state.value.platformRequest!!

        status = other
        model.onIntent(ActionsIntent.RefreshHandler)
        // The worker has not been allowed to publish a fresh result.
        assertFalse("Resume must revoke the queued request immediately", model.acknowledgePlatformRequest(oldRequest.id))
        model.onIntent(resolveWallet)
        assertNull(model.state.value.platformRequest)

        runCurrent()
        assertEquals(other, model.state.value.handler.wallet.status)
        assertFalse(model.acknowledgePlatformRequest(oldRequest.id))
        model.onIntent(resolveWallet)
        assertNull(model.state.value.platformRequest)
        model.onIntent(ActionsIntent.OpenHandlerDetails(other.packageName))
        val freshRequest = model.state.value.platformRequest!!
        assertEquals(PlatformCommand.OpenAppDetails(other.packageName), freshRequest.command)
        assertTrue(model.acknowledgePlatformRequest(freshRequest.id))
    }

    @Test
    fun successfulSystemReturnBlocksRepeatTapUntilProbeCompletes() = runTest {
        val other = HandlerStatus.OtherApp("org.example.wallet", "Wallet")
        var status: HandlerStatus = HandlerStatus.NoSpecificHandler
        val model = model(HandlerProbe { HandlerRouting(HandlerSnapshot(status, emptyList())) })
        runCurrent()
        model.onIntent(resolveWallet)
        val launched = model.state.value.platformRequest!!
        assertTrue(model.acknowledgePlatformRequest(launched.id))

        status = other
        model.onPlatformResult(launched.id, launched = true)
        model.onIntent(resolveWallet)
        assertNull("Returning from the chooser must not re-enable resolution before the probe", model.state.value.platformRequest)

        // onResume may arrive in the same turn as the result.
        model.onIntent(ActionsIntent.RefreshHandler)
        model.onIntent(resolveWallet)
        assertNull(model.state.value.platformRequest)

        runCurrent()
        assertEquals(other, model.state.value.handler.wallet.status)
        assertFalse(model.acknowledgePlatformRequest(launched.id))
        model.onIntent(resolveWallet)
        assertNull(model.state.value.platformRequest)
    }

    @Test
    fun resumeAlsoInvalidatesQueuedAppDetailsEvenIfTheHandlerStaysTheSame() = runTest {
        val other = HandlerStatus.OtherApp("org.example.wallet", "Wallet")
        val model = model(other)
        runCurrent()
        val openDetails = ActionsIntent.OpenHandlerDetails(other.packageName)
        model.onIntent(openDetails)
        val oldRequest = model.state.value.platformRequest!!

        model.onIntent(ActionsIntent.RefreshHandler)
        assertFalse("Resume must also revoke queued app details", model.acknowledgePlatformRequest(oldRequest.id))
        model.onIntent(openDetails)
        assertNull(model.state.value.platformRequest)

        runCurrent()
        assertFalse(model.acknowledgePlatformRequest(oldRequest.id))
        model.onIntent(openDetails)
        val newRequest = model.state.value.platformRequest!!
        assertNotEquals(oldRequest.id, newRequest.id)
        assertEquals(PlatformCommand.OpenAppDetails(other.packageName), newRequest.command)
        assertTrue(model.acknowledgePlatformRequest(newRequest.id))
    }

    private fun TestScope.model(status: HandlerStatus) =
        model(HandlerProbe { HandlerRouting(HandlerSnapshot(status, emptyList())) })

    private fun TestScope.model(probe: HandlerProbe) = ActionsViewModel(
        repository,
        probe,
        ActionLabelResolver { id, _ -> if (id == "ru.nspk.mirpay") "Mir Pay label" else id },
        StandardTestDispatcher(testScheduler),
        assistant,
    ).also(models::add)

    private class FakeAssistantHistoryControl : AssistantHistoryControl {
        @Volatile var enabled = false
        var failToggle = false
        var ignoreToggle = false
        @Volatile var readOverride: (() -> Boolean)? = null

        override fun isEnabled(): Boolean = readOverride?.invoke() ?: enabled

        override fun setEnabled(enabled: Boolean): Boolean {
            if (failToggle) throw SecurityException("blocked")
            if (!ignoreToggle) this.enabled = enabled
            return this.enabled
        }
    }

    private class FakeSettings : SettingsRepository {
        override fun editMenu(edit: com.krayapp.duopress.menu.MenuEdit) = error("Unexpected menu edit: $edit")
        val saved = MutableStateFlow(
            SettingsSnapshot(
                targetId = "ru.nspk.mirpay",
                lockscreenEnabled = true,
                lockscreenActionId = "special:torch",
                vibrateEnabled = true,
                vibrateDurationMs = 40,
                vibratePattern = "single",
                vpnClient = "auto",
                menuItems = listOf("special:torch", "special:camera", "special:vpn", "special:circle_to_search"),
                triggerLog = "",
            ),
        )

        override fun observe() = saved

        var holdPublication = false
        private var unpublished: SettingsSnapshot? = null
        val lockscreenWrites = mutableListOf<Boolean>()

        override fun snapshot(): SettingsSnapshot = unpublished ?: saved.value

        override fun update(change: SettingsChange) {
            val current = snapshot()
            val next = when (change) {
                is SettingsChange.LockscreenEnabled -> {
                    lockscreenWrites += change.enabled
                    current.copy(lockscreenEnabled = change.enabled)
                }
                is SettingsChange.LockscreenAction -> current.copy(lockscreenActionId = change.id)
                else -> error("Unexpected settings change: $change")
            }
            if (holdPublication) unpublished = next else saved.value = next
        }
    }
}
