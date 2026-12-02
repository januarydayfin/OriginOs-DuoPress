package com.krayapp.duopress.platform

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Читает статус фонарика через временную подписку [CameraManager].
 *
 * @param cameraManager системный сервис камеры
 * @param ioDispatcher диспетчер системных запросов к сервису камеры
 * @param registerCallback регистрация наблюдателя через сервис камеры
 * @param unregisterCallback снятие того же наблюдателя после завершения сбора
 */
internal class CameraManagerTorchPlatform(
    private val cameraManager: CameraManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val registerCallback: (CameraManager.TorchCallback, Handler) -> Unit = cameraManager::registerTorchCallback,
    private val unregisterCallback: (CameraManager.TorchCallback) -> Unit = cameraManager::unregisterTorchCallback,
) : TorchPlatform {
    override suspend fun findFlashCameraId(): String? = withContext(context = ioDispatcher) {
        cameraManager.cameraIdList.firstOrNull { cameraId ->
            cameraManager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }

    override fun states(cameraId: String): Flow<TorchState> = callbackFlow {
        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(changedCameraId: String, enabled: Boolean) {
                if (changedCameraId == cameraId) trySend(element = if (enabled) TorchState.On else TorchState.Off)
            }

            override fun onTorchModeUnavailable(changedCameraId: String) {
                if (changedCameraId == cameraId) trySend(element = TorchState.Unavailable)
            }
        }
        registerCallback(callback, Handler(Looper.getMainLooper()))
        awaitClose { unregisterCallback(callback) }
    }.flowOn(context = ioDispatcher)

    override suspend fun setTorchMode(
        cameraId: String,
        enabled: Boolean,
        requestContext: CoroutineContext,
    ) = withContext(context = ioDispatcher) {
        requestContext.ensureActive()
        cameraManager.setTorchMode(cameraId, enabled)
    }
}
