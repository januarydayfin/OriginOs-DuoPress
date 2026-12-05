package com.krayapp.duopress.assistant

import androidx.annotation.MainThread
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.krayapp.duopress.PrefsHelper
import com.krayapp.duopress.data.SettingsRepository
import com.krayapp.duopress.picker.PickerSelection
import com.krayapp.duopress.picker.matchesPickerQuery
import com.krayapp.duopress.platform.AppCatalog
import com.krayapp.duopress.platform.AppEntry
import com.krayapp.duopress.platform.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Два встроенных действия, доступные отдельно кнопке AI Next Up. */
enum class AssistantActionPreset(val id: String) {
    Menu(PrefsHelper.SPECIAL_MENU),
    NotificationHistory(PrefsHelper.SPECIAL_NOTIFICATION_HISTORY),
}

sealed interface AssistantActionIntent {
    data class PickPreset(val preset: AssistantActionPreset) : AssistantActionIntent
    data object UseAiNextUp : AssistantActionIntent
    data class Search(val query: String) : AssistantActionIntent
    data class PickApp(val packageName: String, val query: String) : AssistantActionIntent
    data object ReloadApps : AssistantActionIntent
    data class ChangeManualPackage(val value: String) : AssistantActionIntent
    data object PickManualPackage : AssistantActionIntent
    data object Exit : AssistantActionIntent
}

/**
 * Снимок отдельного выбора действия для кнопки AI Next Up.
 *
 * @property actionId сохранённое действие DuoPress, которое остаётся даже при возврате штатного AI Next Up.
 * @property handlerEnabled фактическое состояние обработчика; `null`, пока оно неизвестно или не читается.
 * @property selection стадия подтверждения выбора, препятствующая повторному назначению во время записи.
 */
data class AssistantActionState(
    val actionId: String = PrefsHelper.DEFAULT_ASSISTANT_ACTION,
    val handlerEnabled: Boolean? = null,
    val query: String = "",
    val manualPackage: String = "",
    val apps: List<AppEntry> = emptyList(),
    val visibleApps: List<AppEntry> = emptyList(),
    val loadingApps: Boolean = true,
    val filteringApps: Boolean = false,
    val appsFailed: Boolean = false,
    val selection: PickerSelection = PickerSelection.Idle,
) {
    val selectionComplete: Boolean get() = selection == PickerSelection.Complete
}

/** Хранит выбор AI Next Up и завершает его только после подтверждения платформенного состояния. */
class AssistantActionViewModel(
    private val repository: SettingsRepository,
    private val catalog: AppCatalog,
    private val selection: AssistantActionSelection,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        AssistantActionState(
            query = savedStateHandle.get<String>(APP_QUERY).orEmpty(),
            manualPackage = savedStateHandle.get<String>(MANUAL_PACKAGE).orEmpty(),
        ),
    )
    val state = mutableState.asStateFlow()
    private var closed = false
    private var selectionCompletionClaimed = false
    private var appsJob: Job? = null
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observe().flowOn(dispatcher).collect { settings ->
                mutableState.update { it.copy(actionId = settings.assistantActionId) }
            }
        }
        viewModelScope.launch {
            val enabled = withContext(dispatcher) { readHandlerEnabled() }
            mutableState.update { it.copy(handlerEnabled = enabled) }
        }
        loadApps()
    }

    /**
     * Принимает выбор плитки, поисковый запрос или выход и запускает подтверждение соответствующего изменения.
     *
     * @param intent пользовательское событие активного экрана AI Next Up.
     */
    @MainThread
    fun onIntent(intent: AssistantActionIntent) {
        if (closed) return
        when (intent) {
            AssistantActionIntent.Exit -> {
                closed = true
                viewModelScope.coroutineContext.cancelChildren()
            }
            is AssistantActionIntent.PickPreset -> selectAction(intent.preset.id)
            AssistantActionIntent.UseAiNextUp -> useAiNextUp()
            is AssistantActionIntent.PickApp -> {
                val current = state.value
                if (current.query == intent.query && !current.loadingApps && !current.filteringApps &&
                    current.visibleApps.any { it.packageName == intent.packageName }
                ) {
                    selectAction(intent.packageName)
                }
            }
            AssistantActionIntent.PickManualPackage -> {
                state.value.manualPackage.trim()
                    .takeIf { it.isNotEmpty() && ':' !in it }
                    ?.let(::selectAction)
            }
            is AssistantActionIntent.ChangeManualPackage -> {
                savedStateHandle[MANUAL_PACKAGE] = intent.value
                mutableState.update { it.copy(manualPackage = intent.value) }
            }
            is AssistantActionIntent.Search -> {
                if (state.value.query == intent.query) return
                savedStateHandle[APP_QUERY] = intent.query
                mutableState.update {
                    it.copy(query = intent.query, visibleApps = emptyList(), filteringApps = true)
                }
                searchApps()
            }
            AssistantActionIntent.ReloadApps -> loadApps()
        }
    }

    /** Подтверждает единственный переход назад только для активной navigation-записи. */
    @MainThread
    fun claimSelectionCompletion(isActiveEntry: Boolean): Boolean {
        if (!isActiveEntry || closed || selectionCompletionClaimed || !state.value.selectionComplete) return false
        selectionCompletionClaimed = true
        return true
    }

    suspend fun icon(packageName: String) = catalog.icon(packageName)

    override fun onCleared() {
        closed = true
    }

    private fun selectAction(id: String) {
        if (!beginSelection()) return
        viewModelScope.launch {
            val (result, enabled) = withContext(dispatcher) {
                try {
                    val enabled = selection.select(id)
                    val result = if (enabled) PickerSelection.Complete else PickerSelection.Failed
                    result to enabled
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    PickerSelection.Failed to readHandlerEnabled()
                }
            }
            mutableState.update { it.copy(selection = result, handlerEnabled = enabled) }
        }
    }

    private fun useAiNextUp() {
        if (!beginSelection()) return
        viewModelScope.launch {
            val (result, enabled) = withContext(dispatcher) {
                try {
                    val disabled = selection.disable()
                    val enabled = selection.isEnabled()
                    val result = if (disabled && !enabled) PickerSelection.Complete else PickerSelection.Failed
                    result to enabled
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    PickerSelection.Failed to readHandlerEnabled()
                }
            }
            mutableState.update { it.copy(selection = result, handlerEnabled = enabled) }
        }
    }

    private fun beginSelection(): Boolean {
        if (state.value.selection in setOf(PickerSelection.Saving, PickerSelection.Complete)) return false
        mutableState.update { it.copy(selection = PickerSelection.Saving) }
        return true
    }

    private fun readHandlerEnabled(): Boolean? = try {
        selection.isEnabled()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun loadApps() {
        appsJob?.cancel()
        searchJob?.cancel()
        mutableState.update {
            it.copy(loadingApps = true, appsFailed = false, visibleApps = emptyList(), filteringApps = true)
        }
        appsJob = viewModelScope.launch {
            try {
                val apps = catalog.apps(AppScope.Installed)
                ensureActive()
                mutableState.update { it.copy(apps = apps, loadingApps = false) }
                searchApps()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                mutableState.update { it.copy(appsFailed = true, loadingApps = false, filteringApps = false) }
            }
        }
    }

    private fun searchApps() {
        searchJob?.cancel()
        val current = state.value
        if (current.loadingApps || current.appsFailed) return
        searchJob = viewModelScope.launch {
            val visible = withContext(dispatcher) {
                val query = current.query.trim()
                current.apps.filter {
                    ensureActive()
                    it.matchesPickerQuery(query)
                }
            }
            ensureActive()
            mutableState.update { it.copy(visibleApps = visible, filteringApps = false) }
        }
    }

    private companion object {
        const val APP_QUERY = "assistant_action_picker_query"
        const val MANUAL_PACKAGE = "assistant_action_picker_manual_package"
    }
}
