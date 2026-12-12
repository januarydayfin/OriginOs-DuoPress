package com.krayapp.duopress

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krayapp.duopress.platform.CameraManagerTorchPlatform
import com.krayapp.duopress.platform.TorchState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Проверяет исполнение действия фонарика без доступа к камере эмулятора. */
@RunWith(AndroidJUnit4::class)
class ActionRunnerTorchTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("vivo_swipe_stub_prefs", Context.MODE_PRIVATE)
    private val sourceIntent = Intent("test.torch")
    private var originalTorch: Boolean? = null
    private var originalLog: String? = null

    @Before
    fun savePreferences() {
        originalTorch = prefs.all["torch_on"] as Boolean?
        originalLog = prefs.getString("last_trigger_log", null)
    }

    /** Восстанавливает наличие и значения обоих ключей независимо от результата теста. */
    @After
    fun restorePreferences() {
        val editor = prefs.edit()
        val previousTorch = originalTorch
        if (previousTorch == null) editor.remove("torch_on") else editor.putBoolean("torch_on", previousTorch)
        editor.putString("last_trigger_log", originalLog)
        assertTrue(editor.commit())
    }

    /** Фактически погашенная вспышка включается даже при сохранённом `true`. */
    @Test
    fun turnsOnWhenFlashIsOffAndLegacyFlagIsTrue() = runBlocking {
        assertTrue(prefs.edit().putBoolean("torch_on", true).commit())
        val platform = FakeTorchPlatform(initialState = TorchState.Off)

        val status = toggle(platform = platform)

        assertEquals(listOf(platform.selectedCameraId to true), platform.commands)
        assertEquals(context.getString(R.string.log_torch_on), status)
        assertLogged(status = status)
        assertTrue(platform.unsubscribed)
        assertEquals(true, prefs.all["torch_on"])
    }

    /** Фактически включённая вспышка гасится даже при сохранённом `false`. */
    @Test
    fun turnsOffWhenFlashIsOnAndLegacyFlagIsFalse() = runBlocking {
        assertTrue(prefs.edit().putBoolean("torch_on", false).commit())
        val platform = FakeTorchPlatform(initialState = TorchState.On)

        val status = toggle(platform = platform)

        assertEquals(listOf(platform.selectedCameraId to false), platform.commands)
        assertEquals(context.getString(R.string.log_torch_off), status)
        assertLogged(status = status)
        assertTrue(platform.unsubscribed)
        assertEquals(false, prefs.all["torch_on"])
    }

    /** При отсутствии первого статуса исполнитель завершает ожидание без команды. */
    @Test
    fun timeoutLogsErrorWithoutCommandAndClosesSubscription() = runBlocking {
        val platform = FakeTorchPlatform()

        val status = withTimeout(timeMillis = 5_000) { toggle(platform = platform) }

        assertEquals(emptyList<Pair<String, Boolean>>(), platform.commands)
        assertEquals(context.getString(R.string.log_torch_error, context.getString(R.string.log_torch_status_timeout)), status)
        assertLogged(status = status)
        assertTrue(platform.unsubscribed)
    }

    /** Недоступная вспышка даёт ошибку недоступности, а не таймаут или команду. */
    @Test
    fun unavailableLogsErrorWithoutCommandAndClosesSubscription() = runBlocking {
        val platform = FakeTorchPlatform(initialState = TorchState.Unavailable)

        val status = withTimeout(timeMillis = 5_000) { toggle(platform = platform) }

        assertEquals(emptyList<Pair<String, Boolean>>(), platform.commands)
        assertEquals(context.getString(R.string.log_torch_error, context.getString(R.string.log_torch_unavailable)), status)
        assertLogged(status = status)
        assertTrue(platform.unsubscribed)
    }

    /** Отмена во время ожидания закрывает подписку, не отправляя команду и не меняя журнал. */
    @Test
    fun cancellationClosesSubscriptionWithoutCommandOrLog() = runBlocking {
        val platform = FakeTorchPlatform()
        val logBefore = PrefsHelper.getLastTriggerLog(context = context)
        val request = launch(start = CoroutineStart.UNDISPATCHED) { toggle(platform = platform) }

        withTimeout(timeMillis = 5_000) { platform.subscribed.await() }
        request.cancelAndJoin()

        assertTrue(platform.unsubscribed)
        assertEquals(emptyList<Pair<String, Boolean>>(), platform.commands)
        assertEquals(logBefore, PrefsHelper.getLastTriggerLog(context = context))
    }

    /** Второй запрос дожидается подтверждения первого, а затем выключает вспышку. */
    @Test
    fun consecutiveRequestsWaitForDelayedConfirmation() {
        verifyDelayedConfirmation(cancelFirst = {})
    }

    /** Отмена инициатора уже отправленной команды не разрешает читать устаревший статус. */
    @Test
    fun cancellationAfterSendDoesNotReleaseNextRequestEarly() {
        verifyDelayedConfirmation(cancelFirst = { cancel() })
    }

    private fun verifyDelayedConfirmation(cancelFirst: Job.() -> Unit) = runBlocking {
        withTimeout(timeMillis = 5_000) {
            val platform = FakeTorchPlatform(initialState = TorchState.Off, confirmCommand = { _, _ -> })
            val first = async { toggle(platform = platform) }
            assertTrue(platform.commandEvents.receive())
            first.cancelFirst()
            val second = async(start = CoroutineStart.UNDISPATCHED) { toggle(platform = platform) }

            assertFalse(second.isCompleted)
            assertFalse(platform.unsubscribed)
            assertEquals(listOf(platform.selectedCameraId to true), platform.commands)
            platform.emitState(state = TorchState.On)

            assertFalse(platform.commandEvents.receive())
            platform.emitState(state = TorchState.Off)
            first.join()
            if (!first.isCancelled) assertEquals(context.getString(R.string.log_torch_on), first.await())
            assertEquals(context.getString(R.string.log_torch_off), second.await())
            assertEquals(listOf(platform.selectedCameraId to true, platform.selectedCameraId to false), platform.commands)
        }
    }

    /** При протухшем кэше On (фактически Off) resync включает вспышку и восстанавливает переключение. */
    @Test
    fun staleOnCacheResyncsAndTurnsFlashlightOn() = runBlocking {
        withTimeout(timeMillis = 5_000) {
            var realState = TorchState.Off
            val platform = FakeTorchPlatform(
                initialState = TorchState.On,
                selectedCameraId = "stale-on-camera",
                confirmCommand = { fake, requested ->
                    if (realState != requested) {
                        realState = requested
                        // При resync в On кэш CameraManagerGlobal уже On, поэтому коллбэк не приходит.
                        if (fake.commands.size > 2) fake.emitState(state = requested)
                    }
                },
            )

            val first = toggle(platform = platform)

            assertEquals(
                listOf(platform.selectedCameraId to false, platform.selectedCameraId to true),
                platform.commands,
            )
            assertEquals(TorchState.On, realState)
            assertEquals(context.getString(R.string.log_torch_on), first)
            assertLogged(status = first)
            assertTrue(platform.unsubscribed)

            val second = toggle(platform = platform)

            assertEquals(
                listOf(
                    platform.selectedCameraId to false,
                    platform.selectedCameraId to true,
                    platform.selectedCameraId to false,
                ),
                platform.commands,
            )
            assertEquals(TorchState.Off, realState)
            assertEquals(context.getString(R.string.log_torch_off), second)
            assertLogged(status = second)
        }
    }

    /** При протухшем кэше Off (фактически On) resync выключает вспышку и восстанавливает переключение. */
    @Test
    fun staleOffCacheResyncsAndTurnsFlashlightOff() = runBlocking {
        withTimeout(timeMillis = 5_000) {
            var realState = TorchState.On
            val platform = FakeTorchPlatform(
                initialState = TorchState.Off,
                selectedCameraId = "stale-off-camera",
                confirmCommand = { fake, requested ->
                    if (realState != requested) {
                        realState = requested
                        if (fake.commands.size > 2) fake.emitState(state = requested)
                    }
                },
            )

            val first = toggle(platform = platform)

            assertEquals(
                listOf(platform.selectedCameraId to true, platform.selectedCameraId to false),
                platform.commands,
            )
            assertEquals(TorchState.Off, realState)
            assertEquals(context.getString(R.string.log_torch_off), first)
            assertLogged(status = first)
            assertTrue(platform.unsubscribed)

            val second = toggle(platform = platform)

            assertEquals(
                listOf(
                    platform.selectedCameraId to true,
                    platform.selectedCameraId to false,
                    platform.selectedCameraId to true,
                ),
                platform.commands,
            )
            assertEquals(TorchState.On, realState)
            assertEquals(context.getString(R.string.log_torch_on), second)
            assertLogged(status = second)
        }
    }

    /** Потеря доступности вспышки во время подтверждения завершается ошибкой без resync-команды. */
    @Test
    fun unavailableDuringConfirmationReturnsErrorWithoutResync() = runBlocking {
        withTimeout(timeMillis = 5_000) {
            val platform = FakeTorchPlatform(
                initialState = TorchState.Off,
                selectedCameraId = "unavailable-confirm-camera",
                confirmCommand = { fake, _ -> fake.emitState(state = TorchState.Unavailable) },
            )

            val status = toggle(platform = platform)

            assertEquals(listOf(platform.selectedCameraId to true), platform.commands)
            assertEquals(
                context.getString(R.string.log_torch_error, context.getString(R.string.log_torch_unavailable)),
                status,
            )
            assertLogged(status = status)
            assertTrue(platform.unsubscribed)
        }
    }

    /** Отмена запроса во время неподтверждённого ожидания не отправляет resync-команду. */
    @Test
    fun cancellationDuringUnconfirmedWaitDoesNotSendResync() = runBlocking {
        withTimeout(timeMillis = 5_000) {
            val logBefore = PrefsHelper.getLastTriggerLog(context = context)
            val platform = FakeTorchPlatform(
                initialState = TorchState.On,
                selectedCameraId = "cancel-unconfirmed-camera",
                confirmCommand = { _, _ -> },
            )
            val request = launch(start = CoroutineStart.UNDISPATCHED) { toggle(platform = platform) }

            assertFalse(platform.commandEvents.receive())
            request.cancelAndJoin()

            assertEquals(listOf(platform.selectedCameraId to false), platform.commands)
            assertEquals(logBefore, PrefsHelper.getLastTriggerLog(context = context))
            assertTrue(platform.unsubscribed)
        }
    }

    /** Ошибка при resync-переключении записывается в журнал как ошибка, а не успех. */
    @Test
    fun resyncFailureLogsErrorAndClosesSubscription() = runBlocking {
        withTimeout(timeMillis = 5_000) {
            val platform = FakeTorchPlatform(
                initialState = TorchState.On,
                selectedCameraId = "resync-error-camera",
                confirmCommand = { fake, _ ->
                    if (fake.commands.size == 2) throw IllegalStateException("camera busy")
                },
            )

            val status = toggle(platform = platform)

            assertEquals(
                listOf(platform.selectedCameraId to false, platform.selectedCameraId to true),
                platform.commands,
            )
            assertEquals(context.getString(R.string.log_torch_error, "camera busy"), status)
            assertLogged(status = status)
            assertTrue(platform.unsubscribed)
        }
    }

    /** Первое событие завершает сбор и снимает тот же Android-колбэк ровно один раз. */
    @Test
    fun androidCallbackIsUnregisteredAfterFirstStatus() {
        verifyAndroidCallbackCleanup { platform, registered ->
            val status = async { platform.states(cameraId = "flash-camera").first() }
            registered.await().onTorchModeChanged("flash-camera", false)
            assertEquals(TorchState.Off, status.await())
        }
    }

    /** Истечение срока ожидания без событий снимает зарегистрированный Android-колбэк. */
    @Test
    fun androidCallbackIsUnregisteredOnTimeout() {
        verifyAndroidCallbackCleanup { platform, registered ->
            val result = withTimeoutOrNull(timeMillis = 1_000) {
                val subscription = launch { platform.states(cameraId = "flash-camera").collect() }
                registered.await()
                subscription.join()
            }
            assertNull(result)
        }
    }

    /** Отмена коллектора снимает Android-колбэк до завершения отмены. */
    @Test
    fun androidCallbackIsUnregisteredOnCancellation() {
        verifyAndroidCallbackCleanup { platform, registered ->
            val subscription = launch { platform.states(cameraId = "flash-camera").collect() }
            registered.await()
            subscription.cancelAndJoin()
        }
    }

    private fun verifyAndroidCallbackCleanup(
        collect: suspend CoroutineScope.(CameraManagerTorchPlatform, CompletableDeferred<CameraManager.TorchCallback>) -> Unit,
    ) = runBlocking {
        withTimeout(timeMillis = 5_000) {
            val manager = checkNotNull(value = context.getSystemService(CameraManager::class.java))
            val registered = CompletableDeferred<CameraManager.TorchCallback>()
            val removed = mutableListOf<CameraManager.TorchCallback>()
            val platform = CameraManagerTorchPlatform(
                cameraManager = manager,
                registerCallback = { callback, _ -> check(value = registered.complete(value = callback)) },
                unregisterCallback = { callback -> removed.add(element = callback) },
            )

            collect(this, platform, registered)

            assertEquals(1, removed.size)
            assertSame(registered.await(), removed.single())
        }
    }

    private suspend fun toggle(platform: FakeTorchPlatform) = ActionRunner.toggleFlashlight(
        context = context,
        sourceIntent = sourceIntent,
        targetPkg = PrefsHelper.SPECIAL_TORCH,
        platform = platform,
    )

    private fun assertLogged(status: String) {
        assertTrue(PrefsHelper.getLastTriggerLog(context = context).orEmpty().endsWith(suffix = "Target: special:torch\nStatus: $status"))
    }
}
