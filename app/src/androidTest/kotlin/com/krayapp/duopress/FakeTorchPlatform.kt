package com.krayapp.duopress

import com.krayapp.duopress.platform.TorchPlatform
import com.krayapp.duopress.platform.TorchState
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow

/**
 * Подставляет управляемое состояние вспышки и запоминает отправленные команды.
 *
 * @param initialState первое событие; `null` оставляет подписчика ждать до отмены
 * @param confirmCommand действие после записи команды; по умолчанию имитирует немедленный ответ камеры
 */
internal class FakeTorchPlatform(
    initialState: TorchState? = null,
    val selectedCameraId: String = "flash-camera",
    private val confirmCommand: (FakeTorchPlatform, TorchState) -> Unit = { platform, state ->
        platform.emitState(state = state)
    },
) : TorchPlatform {
    val commands = mutableListOf<Pair<String, Boolean>>()
    val commandEvents = Channel<Boolean>(capacity = Channel.UNLIMITED)
    val subscribed = CompletableDeferred<Unit>()
    private val reportedState = MutableStateFlow(value = initialState)
    var unsubscribed = false
        private set

    override suspend fun findFlashCameraId() = selectedCameraId

    override fun states(cameraId: String) = flow {
        check(cameraId == selectedCameraId)
        subscribed.complete(value = Unit)
        try {
            reportedState.filterNotNull().collect { emit(value = it) }
        } finally {
            unsubscribed = true
        }
    }

    override suspend fun setTorchMode(cameraId: String, enabled: Boolean, requestContext: CoroutineContext) {
        requestContext.ensureActive()
        commands += cameraId to enabled
        commandEvents.trySend(element = enabled)
        confirmCommand(this, if (enabled) TorchState.On else TorchState.Off)
    }

    fun emitState(state: TorchState) {
        reportedState.value = state
    }
}
