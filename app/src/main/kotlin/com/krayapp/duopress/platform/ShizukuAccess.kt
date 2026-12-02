package com.krayapp.duopress.platform

import com.krayapp.duopress.ShizukuShortcuts
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Перепроверяет доступ при подписке, изменении Binder и ответе на запрос разрешения.
 *
 * @param status синхронная проверка готовности сервиса и разрешения DuoPress.
 * @param dispatcher диспетчер для вызова [status] вне потока интерфейса.
 * @return поток доступности без повторов; обработчики снимаются при прекращении сбора.
 */
internal fun shizukuAccessChanges(
    status: () -> ShizukuShortcuts.Status = ShizukuShortcuts::checkStatus,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): Flow<Boolean> = callbackFlow {
    val received = Shizuku.OnBinderReceivedListener { trySend(Unit) }
    val dead = Shizuku.OnBinderDeadListener { trySend(Unit) }
    val permission = Shizuku.OnRequestPermissionResultListener { _, _ -> trySend(Unit) }
    Shizuku.addBinderReceivedListener(received)
    Shizuku.addBinderDeadListener(dead)
    Shizuku.addRequestPermissionResultListener(permission)
    trySend(Unit)
    awaitClose {
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(dead)
        Shizuku.removeRequestPermissionResultListener(permission)
    }
}.conflate().map { withContext(dispatcher) { status() == ShizukuShortcuts.Status.OK } }.distinctUntilChanged()
