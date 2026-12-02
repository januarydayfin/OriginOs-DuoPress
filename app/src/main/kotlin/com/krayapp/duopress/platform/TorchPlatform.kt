package com.krayapp.duopress.platform

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow

/** Даёт исполнителю доступ к текущему состоянию вспышки и системной команде переключения. */
internal interface TorchPlatform {
    /** Возвращает ID первой камеры со вспышкой или `null`, если такой камеры нет. */
    suspend fun findFlashCameraId(): String?

    /**
     * Наблюдает за вспышкой выбранной камеры, начиная с системного снимка её состояния.
     *
     * Каждый сбор создаёт отдельную подписку, которая закрывается при его завершении.
     *
     * @param cameraId ID камеры со вспышкой
     * @return поток состояний только указанной камеры
     */
    fun states(cameraId: String): Flow<TorchState>

    /**
     * Запрашивает изменение режима вспышки без открытия камеры.
     *
     * @param cameraId ID камеры со вспышкой
     * @param enabled требуемое состояние вспышки
     * @param requestContext контекст жеста; его отмена проверяется непосредственно перед отправкой
     * @throws CancellationException если запрос отменён до отправки
     */
    suspend fun setTorchMode(cameraId: String, enabled: Boolean, requestContext: CoroutineContext)
}

internal enum class TorchState { On, Off, Unavailable }
