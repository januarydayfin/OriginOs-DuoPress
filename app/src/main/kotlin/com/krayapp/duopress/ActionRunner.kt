package com.krayapp.duopress

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraManager
import android.os.Build
import android.provider.MediaStore
import com.krayapp.duopress.platform.CameraManagerTorchPlatform
import com.krayapp.duopress.platform.CircleToSearchOutcome
import com.krayapp.duopress.platform.ShortcutServiceClient
import com.krayapp.duopress.platform.openNotificationHistory
import com.krayapp.duopress.platform.TorchPlatform
import com.krayapp.duopress.platform.TorchState
import java.lang.reflect.InvocationTargetException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Общий исполнитель действий для системной точки входа Vivo и меню. */
class ActionRunner private constructor() {
    companion object {
        private const val TORCH_STATUS_TIMEOUT_MS = 1_000L
        private const val TORCH_CONFIRMATION_TIMEOUT_MS = 500L
        private const val TORCH_RESYNC_WINDOW_MS = 1_000L
        private val torchMutex = Mutex()
        private val unconfirmedTorchModes = mutableMapOf<String, UnconfirmedTorchMode>()

        /** Убирает только крайние символы U+0000..U+0020, как Java String.trim(). */
        @JvmStatic
        fun normalize(id: String?): String? = id?.trim { it <= ' ' }?.takeIf(String::isNotEmpty)

        /** Выполняет действие и возвращает записанный в журнал статус. */
        @JvmStatic
        suspend fun runAction(context: Context, actionId: String?, sourceIntent: Intent?): String {
            val normalized = normalize(actionId)
            if (normalized == null) {
                PrefsHelper.saveTriggerLog(context, sourceIntent, null, context.getString(R.string.log_reason_not_set))
                return context.getString(R.string.log_reason_not_set)
            }

            var id = normalized
            try {
                if (ShortcutAction.isAction(id)) {
                    return launchShortcut(context, id, sourceIntent)
                }
                if (id.startsWith(PrefsHelper.SPECIAL_PREFIX)) {
                    return runSpecial(context, id, sourceIntent)
                }
                if (id.startsWith(PrefsHelper.APP_PREFIX)) {
                    val pkg = PrefsHelper.appPackageOf(id)
                    if (pkg == null) {
                        val bad = context.getString(R.string.log_app_not_found, id)
                        PrefsHelper.saveTriggerLog(context, sourceIntent, id, bad)
                        return bad
                    }
                    id = pkg
                }
                return launchApp(context, id, sourceIntent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = context.getString(R.string.log_action_failed, safeMsg(e))
                PrefsHelper.saveTriggerLog(context, sourceIntent, id, status)
                return status
            }
        }

        private suspend fun launchShortcut(
            context: Context,
            id: String,
            sourceIntent: Intent?,
            dispatcher: CoroutineDispatcher = Dispatchers.IO,
        ): String = withContext(dispatcher) {
            try {
                val shortcut = ShortcutAction.parse(id)
                if (shortcut == null) {
                    return@withContext saveShortcutResult(
                        context, sourceIntent, id, context.getString(R.string.log_shortcut_invalid, id),
                    )
                }

                val status = ShizukuShortcuts.checkStatus()
                if (status != ShizukuShortcuts.Status.OK) {
                    val messageRes = when (status) {
                        ShizukuShortcuts.Status.UNAVAILABLE -> R.string.shortcut_shizuku_unavailable
                        ShizukuShortcuts.Status.PRE_V13 -> R.string.shortcut_shizuku_pre_v13
                        ShizukuShortcuts.Status.PERMISSION_DENIED -> R.string.shortcut_permission_required
                        ShizukuShortcuts.Status.UNSUPPORTED_UID -> R.string.shortcut_unsupported_uid
                        ShizukuShortcuts.Status.UNSUPPORTED_API -> R.string.shortcut_unsupported_api
                        else -> R.string.shortcut_shizuku_unavailable
                    }
                    return@withContext saveShortcutResult(context, sourceIntent, id, context.getString(messageRes))
                }

                ShizukuShortcuts.startShortcut(context, shortcut.packageName, shortcut.shortcutId)
                var label: String? = shortcut.label
                if (label == null || label.trim { it <= ' ' }.isEmpty()) {
                    label = shortcut.shortcutId
                }
                saveShortcutResult(
                    context, sourceIntent, id, context.getString(shortcutLaunchStatus(Build.VERSION.SDK_INT), label),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saveShortcutResult(context, sourceIntent, id, context.getString(R.string.log_shortcut_failed, safeMsg(e)))
            } catch (e: LinkageError) {
                saveShortcutResult(context, sourceIntent, id, context.getString(R.string.log_shortcut_failed, safeMsg(e)))
            }
        }

        private fun saveShortcutResult(context: Context, sourceIntent: Intent?, id: String, result: String): String {
            PrefsHelper.saveTriggerLog(context, sourceIntent, id, result)
            return result
        }

        /**
         * Выполняет встроенное special-действие и записывает его результат в общий журнал.
         *
         * @param context контекст для запуска действий и локализации результата.
         * @param id канонический идентификатор встроенного действия.
         * @param sourceIntent исходное системное событие для диагностики.
         * @param openHistory стратегия открытия системной истории уведомлений.
         * @return локализованный статус выполнения или причина отказа.
         * @throws CancellationException если ожидание действия отменено вызывающей корутиной.
         */
        internal suspend fun runSpecial(
            context: Context,
            id: String,
            sourceIntent: Intent?,
            openHistory: () -> Boolean = { openNotificationHistory(context) },
        ): String = when (id) {
            PrefsHelper.SPECIAL_TORCH -> toggleFlashlight(context = context, sourceIntent = sourceIntent, targetPkg = id)
            PrefsHelper.SPECIAL_CAMERA -> launchCamera(context, sourceIntent, id)
            PrefsHelper.SPECIAL_CIRCLE_TO_SEARCH -> requestCircleToSearch(context, sourceIntent, id)
            PrefsHelper.SPECIAL_VPN -> {
                val clientSetting = PrefsHelper.getVpnClient(context)
                val vpnResult = VpnController.controlVpn(context, clientSetting, "toggle")
                PrefsHelper.saveTriggerLog(context, sourceIntent, id, vpnResult)
                vpnResult
            }
            PrefsHelper.SPECIAL_MENU -> {
                try {
                    val menu = Intent(context, MenuActivity::class.java)
                    menu.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION,
                    )
                    context.startActivity(menu)
                    val ok = context.getString(R.string.log_menu_opened)
                    PrefsHelper.saveTriggerLog(context, sourceIntent, id, ok)
                    ok
                } catch (e: Exception) {
                    val fail = context.getString(R.string.log_menu_failed, safeMsg(e))
                    PrefsHelper.saveTriggerLog(context, sourceIntent, id, fail)
                    fail
                }
            }
            PrefsHelper.SPECIAL_NOTIFICATION_HISTORY -> {
                val opened = openHistory()
                val status = context.getString(if (opened) R.string.log_history_opened else R.string.log_history_failed)
                PrefsHelper.saveTriggerLog(context, sourceIntent, id, status)
                status
            }
            else -> {
                val unknown = context.getString(R.string.log_unknown_special, id)
                PrefsHelper.saveTriggerLog(context, sourceIntent, id, unknown)
                unknown
            }
        }

        private suspend fun requestCircleToSearch(context: Context, sourceIntent: Intent?, id: String): String {
            val status = try {
                if (context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
                    context.getString(R.string.log_circle_locked)
                } else {
                    when (val outcome = ShortcutServiceClient.get(context).requestCircleToSearch()) {
                        CircleToSearchOutcome.Accepted -> context.getString(R.string.log_circle_requested)
                        CircleToSearchOutcome.RepairedAndAccepted ->
                            context.getString(R.string.log_circle_repaired_requested)
                        CircleToSearchOutcome.GoogleAssistantMissing ->
                            context.getString(R.string.log_circle_google_missing)
                        is CircleToSearchOutcome.Rejected -> {
                            val assistant = outcome.currentAssistant ?: context.getString(R.string.circle_assistant_none)
                            val resId = if (outcome.repaired) {
                                R.string.log_circle_rejected_after_repair
                            } else {
                                R.string.log_circle_rejected_with_assistant
                            }
                            context.getString(resId, assistant)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.getString(R.string.log_circle_failed, safeMsg(e))
            }
            PrefsHelper.saveTriggerLog(context, sourceIntent, id, status)
            return status
        }

        /**
         * Переключает фонарик по свежему статусу Android и записывает подтверждённый результат или ошибку.
         *
         * @param context контекст для доступа к сервису камеры и журналу
         * @param sourceIntent исходное событие жеста или меню для журнала
         * @param targetPkg идентификатор действия для журнала
         * @return локализованный статус переключения или причина ошибки
         * @throws CancellationException если запрос отменён
         */
        @JvmStatic
        suspend fun toggleFlashlight(context: Context, sourceIntent: Intent?, targetPkg: String?): String {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                val msg = context.getString(R.string.log_torch_api)
                PrefsHelper.saveTriggerLog(context = context, intent = sourceIntent, launchedTarget = targetPkg, status = msg)
                return msg
            }
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager?
            if (cm == null) {
                val msg = context.getString(R.string.log_torch_no_manager)
                PrefsHelper.saveTriggerLog(context = context, intent = sourceIntent, launchedTarget = targetPkg, status = msg)
                return msg
            }
            return toggleFlashlight(
                context = context,
                sourceIntent = sourceIntent,
                targetPkg = targetPkg,
                platform = CameraManagerTorchPlatform(cameraManager = cm),
            )
        }

        /**
         * Сериализует чтение, переключение и подтверждение вспышки, не используя сохранённый флаг.
         *
         * После отправки команды подтверждение ожидается даже при отмене инициатора.
         * Если подтверждение не пришло при активном жесте, кэш `CameraManagerGlobal` считается
         * устаревшим (на стороне `CameraService` вспышка уже была в целевом состоянии, поэтому
         * коллбэк не пришёл) и выполняется пересинхронизация переключением в противоположное состояние.
         * Если инициатор отменён до подтверждения, защитное окно не даёт немедленному повтору
         * сработать по устаревшему снимку.
         *
         * @param context контекст для локализации статуса и записи журнала
         * @param sourceIntent исходное событие для журнала
         * @param targetPkg идентификатор действия для журнала
         * @param platform источник текущего статуса и получатель команды переключения
         * @return записанный в журнал статус
         * @throws CancellationException если запрос отменён
         */
        internal suspend fun toggleFlashlight(
            context: Context,
            sourceIntent: Intent?,
            targetPkg: String?,
            platform: TorchPlatform,
        ): String = torchMutex.withLock {
            val status = try {
                switchTorch(context = context, platform = platform)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.getString(R.string.log_torch_error, safeMsg(t = e))
            }
            currentCoroutineContext().ensureActive()
            PrefsHelper.saveTriggerLog(context = context, intent = sourceIntent, launchedTarget = targetPkg, status = status)
            status
        }

        private suspend fun switchTorch(context: Context, platform: TorchPlatform): String = supervisorScope {
            val cameraId = platform.findFlashCameraId()
                ?: return@supervisorScope context.getString(R.string.log_torch_no_flash)
            unconfirmedTorchModes.entries.removeAll { it.value.retryAt.hasPassedNow() }
            val pending = unconfirmedTorchModes[cameraId]?.state
            val requestScope = this
            val requestContext = currentCoroutineContext()
            // Подписка переживает отмену Activity после отправки, но ожидание первого статуса — нет.
            withContext(context = NonCancellable) {
                coroutineScope {
                    val subscription = platform.states(cameraId = cameraId).produceIn(scope = this)
                    val states = subscription.receiveAsFlow()
                    val initialState = requestScope.async {
                        withTimeoutOrNull(timeMillis = TORCH_STATUS_TIMEOUT_MS) {
                            states.firstOrNull { pending == null || it == pending || it == TorchState.Unavailable }
                        }
                    }
                    try {
                        val initial = initialState.await()
                        val expected = when (initial) {
                            TorchState.On -> TorchState.Off
                            TorchState.Off -> TorchState.On
                            TorchState.Unavailable -> return@coroutineScope torchError(
                                context = context,
                                reason = R.string.log_torch_unavailable,
                            )
                            null -> {
                                val reason = if (pending == null) {
                                    R.string.log_torch_status_timeout
                                } else {
                                    R.string.log_torch_confirmation_timeout
                                }
                                return@coroutineScope torchError(context = context, reason = reason)
                            }
                        }
                        unconfirmedTorchModes.remove(key = cameraId)
                        requestContext.ensureActive()
                        platform.setTorchMode(
                            cameraId = cameraId,
                            enabled = expected == TorchState.On,
                            requestContext = requestContext,
                        )
                        unconfirmedTorchModes[cameraId] = UnconfirmedTorchMode(
                            state = expected,
                            retryAt = TimeSource.Monotonic.markNow() +
                                (TORCH_CONFIRMATION_TIMEOUT_MS + TORCH_RESYNC_WINDOW_MS).milliseconds,
                        )
                        val confirmed = withTimeoutOrNull(timeMillis = TORCH_CONFIRMATION_TIMEOUT_MS) {
                            states.firstOrNull { it == expected || it == TorchState.Unavailable }
                        }
                        when (confirmed) {
                            expected -> {
                                unconfirmedTorchModes.remove(key = cameraId)
                                torchStatus(context = context, state = expected)
                            }
                            TorchState.Unavailable -> {
                                unconfirmedTorchModes.remove(key = cameraId)
                                torchError(context = context, reason = R.string.log_torch_unavailable)
                            }
                            else -> {
                                // CameraService не шлёт onTorchStatusChanged, если вспышка уже была в expected
                                // (протухший кэш CameraManagerGlobal после заморозки процесса).
                                // Переключаем в initial: сервер реально меняет состояние, а кэш снова совпадает с ним.
                                requestContext.ensureActive()
                                unconfirmedTorchModes.remove(key = cameraId)
                                platform.setTorchMode(
                                    cameraId = cameraId,
                                    enabled = initial == TorchState.On,
                                    requestContext = requestContext,
                                )
                                torchStatus(context = context, state = initial)
                            }
                        }
                    } finally {
                        initialState.cancel()
                        subscription.cancel()
                    }
                }
            }
        }

        private fun torchStatus(context: Context, state: TorchState): String =
            context.getString(if (state == TorchState.On) R.string.log_torch_on else R.string.log_torch_off)

        private fun torchError(context: Context, reason: Int): String =
            context.getString(R.string.log_torch_error, context.getString(reason))

        /** Сначала пробует защищённую камеру для локскрина, затем обычную. */
        @JvmStatic
        fun launchCamera(context: Context, sourceIntent: Intent?, targetPkg: String?): String {
            try {
                val pm = context.packageManager
                var secure = true
                var camera = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE)
                if (camera.resolveActivity(pm) == null) {
                    camera = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                    secure = false
                }
                if (camera.resolveActivity(pm) == null) {
                    val msg = context.getString(R.string.log_camera_not_found)
                    PrefsHelper.saveTriggerLog(context, sourceIntent, targetPkg, msg)
                    return msg
                }
                camera.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
                )
                context.startActivity(camera)
                val ok = context.getString(if (secure) R.string.log_camera_ok_secure else R.string.log_camera_ok)
                PrefsHelper.saveTriggerLog(context, sourceIntent, targetPkg, ok)
                return ok
            } catch (e: Exception) {
                val msg = context.getString(R.string.log_camera_error, safeMsg(e))
                PrefsHelper.saveTriggerLog(context, sourceIntent, targetPkg, msg)
                return msg
            }
        }

        private fun getAppLabel(context: Context, pkg: String?): String? {
            if (pkg.isNullOrEmpty()) return pkg
            try {
                val pm = context.packageManager
                val label: CharSequence? = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))
                if (!label.isNullOrEmpty()) return label.toString()
            } catch (_: Exception) {
            }
            return pkg
        }

        @JvmStatic
        fun launchApp(context: Context, targetPkg: String?, sourceIntent: Intent?): String {
            // Защита от прямых вызовов с id в формате меню ("app:<packageName>").
            val packageName = PrefsHelper.appPackageOf(targetPkg) ?: targetPkg

            if (getSelfPackage(context)!!.equals(packageName)) {
                val reason = context.getString(R.string.log_reason_self)
                PrefsHelper.saveTriggerLog(context, sourceIntent, packageName, reason)
                return reason
            }

            val pm = context.packageManager

            // Для Vivo Wallet первым пробуем его NFC-ключ (NewSwipeActivity).
            if (packageName == "com.vivo.wallet") {
                try {
                    val walletKeyIntent = Intent(SwipeEntryActivity.ACTION_VIVO_SWIPE)
                    walletKeyIntent.addCategory(Intent.CATEGORY_DEFAULT)
                    walletKeyIntent.component = ComponentName("com.vivo.wallet", "com.vivo.pay.swing.activity.NewSwipeActivity")
                    walletKeyIntent.putExtra("lb_from", "2")
                    walletKeyIntent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                    )
                    context.startActivity(walletKeyIntent)
                    val ok = context.getString(R.string.log_wallet_ok)
                    PrefsHelper.saveTriggerLog(context, sourceIntent, packageName, ok)
                    return ok
                } catch (_: Exception) {
                    // Пробуем обычные способы запуска.
                }
            }

            try {
                // Прямой Java-вызов launchApp мог передать null и затем попасть в fallback.
                @Suppress("ARGUMENT_TYPE_MISMATCH")
                val launchIntent = pm.getLaunchIntentForPackage(packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                    )
                    context.startActivity(launchIntent)
                    val ok = context.getString(R.string.log_app_ok, getAppLabel(context, packageName))
                    PrefsHelper.saveTriggerLog(context, sourceIntent, packageName, ok)
                    return ok
                }
            } catch (_: Exception) {
                // Переходим к fallback.
            }

            try {
                val mainQuery = Intent(Intent.ACTION_MAIN)
                mainQuery.addCategory(Intent.CATEGORY_LAUNCHER)
                mainQuery.setPackage(packageName)
                val matches = pm.queryIntentActivities(mainQuery, 0)
                val chosen = pickLauncherActivity(matches)
                if (chosen != null && chosen.activityInfo != null) {
                    val explicit = Intent(Intent.ACTION_MAIN)
                    explicit.addCategory(Intent.CATEGORY_LAUNCHER)
                    explicit.component = ComponentName(chosen.activityInfo.packageName, chosen.activityInfo.name)
                    explicit.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                    )
                    context.startActivity(explicit)
                    val ok = context.getString(R.string.log_app_ok, getAppLabel(context, packageName))
                    PrefsHelper.saveTriggerLog(context, sourceIntent, packageName, ok)
                    return ok
                }

                val mainOnly = Intent(Intent.ACTION_MAIN)
                mainOnly.setPackage(packageName)
                val mainOnlyMatches = pm.queryIntentActivities(mainOnly, 0)
                if (!mainOnlyMatches.isNullOrEmpty()) {
                    val ri = mainOnlyMatches[0]
                    if (ri.activityInfo != null) {
                        val explicit = Intent(Intent.ACTION_MAIN)
                        explicit.component = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
                        explicit.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                        )
                        context.startActivity(explicit)
                        val ok = context.getString(R.string.log_app_ok, getAppLabel(context, packageName))
                        PrefsHelper.saveTriggerLog(context, sourceIntent, packageName, ok)
                        return ok
                    }
                }
            } catch (e: Exception) {
                val fail = context.getString(R.string.log_app_error, safeMsg(e))
                PrefsHelper.saveTriggerLog(context, sourceIntent, packageName, fail)
                return fail
            }

            val notFound = context.getString(R.string.log_app_not_found, packageName)
            PrefsHelper.saveTriggerLog(context, sourceIntent, packageName, notFound)
            return notFound
        }

        private fun pickLauncherActivity(matches: List<ResolveInfo?>?): ResolveInfo? {
            if (matches.isNullOrEmpty()) return null
            for (ri in matches) {
                if (ri == null || ri.activityInfo == null) continue
                if (ri.filter?.hasCategory(Intent.CATEGORY_LAUNCHER) == true) return ri
            }
            return matches[0]
        }

        @JvmStatic
        fun getSelfPackage(context: Context): String? = context.packageName

        @JvmStatic
        fun safeMsg(t: Throwable?): String {
            var cause = t ?: return ""
            while (true) {
                val next = (cause as? InvocationTargetException)?.targetException ?: cause.cause
                if (next == null || next === cause) break
                cause = next
            }
            return cause.message ?: cause.javaClass.simpleName
        }
    }
}

private data class UnconfirmedTorchMode(val state: TorchState, val retryAt: TimeMark)

/**
 * Выбирает статус для журнала: на Android 11 LauncherApps не подтверждает открытие окна.
 *
 * @param sdkInt уровень API устройства.
 * @return строковый ресурс результата запуска или подтверждения отправки запроса.
 */
internal fun shortcutLaunchStatus(sdkInt: Int): Int =
    if (sdkInt >= Build.VERSION_CODES.S) R.string.log_shortcut_ok else R.string.log_shortcut_requested
