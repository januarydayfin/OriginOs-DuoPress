package com.krayapp.duopress.actions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.krayapp.duopress.PrefsHelper
import com.krayapp.duopress.data.SettingsChange
import com.krayapp.duopress.data.SettingsRepository
import com.krayapp.duopress.data.SettingsSnapshot
import com.krayapp.duopress.platform.AssistantHistoryControl
import com.krayapp.duopress.platform.HandlerProbe
import com.krayapp.duopress.platform.HandlerRouting
import com.krayapp.duopress.platform.HandlerStatus
import com.krayapp.duopress.platform.PlatformCommand
import com.krayapp.duopress.platform.PlatformRequest
import com.krayapp.duopress.platform.SwipeRoute
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Состояние общего сценария «Действия» и экрана блокировки.
 *
 * @property settings сохранённые настройки; `null`, пока не получен первый снимок.
 * @property platformRequest запрос, ещё не подтверждённый исполняющим хостом.
 * @property handlerRefreshing пока проверка не завершена, прежний статус виден, но команды заблокированы.
 */
data class ActionsState(
    val settings: SettingsSnapshot? = null,
    val targetLabel: String? = null,
    val lockscreenLabel: String? = null,
    val handler: HandlerRouting = HandlerRouting(),
    val platformRequest: PlatformRequest? = null,
    val platformLaunchFailed: Boolean = false,
    val assistantHistoryEnabled: Boolean? = null,
    val assistantHistoryToggleFailed: Boolean = false,
    internal val assistantToggleBusy: Boolean = false,
    internal val inFlightRequestId: Long? = null,
    internal val handlerRefreshing: Boolean = false,
) {
    internal val platformBusy: Boolean get() = handlerRefreshing || platformRequest != null || inFlightRequestId != null
}

sealed interface ActionsIntent {
    data object RefreshHandler : ActionsIntent
    data object ToggleAssistantHistory : ActionsIntent
    /** Открывает системный выбор для маршрута, рядом с которым пользователь нажал кнопку. */
    data class ResolveHandler(val route: SwipeRoute) : ActionsIntent
    data class OpenHandlerDetails(val packageName: String) : ActionsIntent
    data object ToggleLockscreen : ActionsIntent
    data class SelectLockscreenAction(val id: String) : ActionsIntent
}

/**
 * Хранит состояние двух экранов; Android-навигацию и исполнение внешних команд оставляет хосту.
 *
 * @param repository общий источник сохранённых настроек.
 * @param handlerProbe источник текущего результата маршрутизации Vivo Intent.
 * @param labelResolver источник подписей для сохранённых действий; без него отображаются ID.
 * @param dispatcher фоновый диспетчер для чтений, записей и платформенных проб.
 */
class ActionsViewModel(
    private val repository: SettingsRepository,
    private val handlerProbe: HandlerProbe,
    private val labelResolver: ActionLabelResolver = ActionLabelResolver { id, _ -> id },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val assistantHistoryControl: AssistantHistoryControl,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ActionsState())
    val state = mutableState.asStateFlow()
    private val settingsWrites = Mutex()
    private var handlerRefresh: Job? = null
    private var assistantHistoryGeneration = 0L

    init {
        viewModelScope.launch(dispatcher) {
            repository.observe().collect { settings ->
                val targetLabel = labelResolver.resolve(settings.targetId, settings.vpnClient)
                val lockscreenLabel = labelResolver.resolve(settings.lockscreenActionId, settings.vpnClient)
                mutableState.update {
                    it.copy(settings = settings, targetLabel = targetLabel, lockscreenLabel = lockscreenLabel)
                }
            }
        }
        refreshHandler()
    }

    /** Принимает намерение от экрана или от хоста в главном потоке. */
    fun onIntent(intent: ActionsIntent) {
        when (intent) {
            ActionsIntent.RefreshHandler -> refreshHandler()
            ActionsIntent.ToggleAssistantHistory -> toggleAssistantHistory()
            is ActionsIntent.ResolveHandler -> requestPlatformCommand(PlatformCommand.ResolveHandler(intent.route))
            is ActionsIntent.OpenHandlerDetails ->
                requestPlatformCommand(PlatformCommand.OpenAppDetails(intent.packageName))
            ActionsIntent.ToggleLockscreen -> save {
                SettingsChange.LockscreenEnabled(!repository.snapshot().lockscreenEnabled)
            }
            is ActionsIntent.SelectLockscreenAction -> if (intent.id in lockscreenActionIds) {
                save { SettingsChange.LockscreenAction(intent.id) }
            }
        }
    }

    /**
     * Помечает запрос исполняемым перед вызовом Android, чтобы другой хост не повторил запуск.
     *
     * @param id идентификатор запроса, который получил хост.
     * @return `true` только у хоста, который первым подтвердил ещё актуальный запрос.
     */
    fun acknowledgePlatformRequest(id: Long): Boolean {
        while (true) {
            val current = state.value
            if (current.handlerRefreshing || current.platformRequest?.id != id) return false
            val acknowledged = current.copy(platformRequest = null, inFlightRequestId = id)
            if (mutableState.compareAndSet(current, acknowledged)) return true
        }
    }

    /**
     * Завершает исполнение подтверждённого запроса на Main. После успешного возврата перечитывает статус.
     *
     * @param id идентификатор запроса, который исполнил хост.
     * @param launched удалось ли открыть системный экран, независимо от выбора пользователя в нём.
     */
    fun onPlatformResult(id: Long, launched: Boolean) {
        while (true) {
            val current = state.value
            if (current.inFlightRequestId != id) return
            val completed = current.copy(
                inFlightRequestId = null,
                platformLaunchFailed = !launched,
                handlerRefreshing = launched || current.handlerRefreshing,
            )
            if (mutableState.compareAndSet(current, completed)) break
        }
        if (launched) startHandlerProbe()
    }

    private fun refreshHandler() {
        mutableState.update { it.copy(handlerRefreshing = true, platformRequest = null) }
        startHandlerProbe()
    }

    private fun startHandlerProbe() {
        handlerRefresh?.cancel()
        val assistantGeneration = assistantHistoryGeneration
        handlerRefresh = viewModelScope.launch {
            val handler = withContext(dispatcher) { handlerProbe.inspect() }
            val enabled = try {
                withContext(dispatcher) { assistantHistoryControl.isEnabled() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            mutableState.update {
                if (assistantGeneration != assistantHistoryGeneration || it.assistantToggleBusy) {
                    it.copy(handler = handler, handlerRefreshing = false)
                } else {
                    it.copy(
                        handler = handler,
                        handlerRefreshing = false,
                        assistantHistoryEnabled = enabled,
                        assistantHistoryToggleFailed = enabled == null,
                    )
                }
            }
        }
    }

    private fun toggleAssistantHistory() {
        val current = state.value
        if (current.assistantHistoryEnabled == null || current.assistantToggleBusy) return
        assistantHistoryGeneration++
        mutableState.update { it.copy(assistantToggleBusy = true, assistantHistoryToggleFailed = false) }
        viewModelScope.launch {
            val (enabled, failed) = withContext(dispatcher) {
                try {
                    val requested = !assistantHistoryControl.isEnabled()
                    val actual = assistantHistoryControl.setEnabled(requested)
                    actual to (actual != requested)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    val actual = try {
                        assistantHistoryControl.isEnabled()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    actual to true
                }
            }
            assistantHistoryGeneration++
            mutableState.update {
                it.copy(
                    assistantHistoryEnabled = enabled,
                    assistantHistoryToggleFailed = failed,
                    assistantToggleBusy = false,
                )
            }
        }
    }

    private fun requestPlatformCommand(command: PlatformCommand) {
        var request: PlatformRequest? = null
        mutableState.update {
            if (it.platformBusy || !command.matches(it.handler)) it
            else it.copy(
                platformRequest = request ?: PlatformRequest.create(command).also { created -> request = created },
                platformLaunchFailed = false,
            )
        }
    }

    private fun save(change: () -> SettingsChange) {
        viewModelScope.launch {
            settingsWrites.withLock {
                withContext(dispatcher) { repository.update(change()) }
            }
        }
    }
}

private fun PlatformCommand.matches(handler: HandlerRouting): Boolean = when (this) {
    is PlatformCommand.ResolveHandler -> handler[route]?.status == HandlerStatus.NoSpecificHandler
    is PlatformCommand.OpenAppDetails -> listOf(handler.wallet, handler.baseApp).any {
        (it?.status as? HandlerStatus.OtherApp)?.packageName == packageName
    }
    is PlatformCommand.PreviewVibration, PlatformCommand.TestAction,
    PlatformCommand.RequestShortcutPermission, PlatformCommand.OpenShizuku, is PlatformCommand.PreviewMenu -> false
}

internal val lockscreenActionIds = setOf(PrefsHelper.SPECIAL_TORCH, PrefsHelper.SPECIAL_CAMERA)
