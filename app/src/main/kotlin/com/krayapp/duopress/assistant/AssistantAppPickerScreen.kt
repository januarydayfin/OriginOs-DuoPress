package com.krayapp.duopress.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.krayapp.duopress.PrefsHelper
import com.krayapp.duopress.R
import com.krayapp.duopress.picker.AppSearchList
import com.krayapp.duopress.picker.PickerMessage
import com.krayapp.duopress.picker.PickerSearchField
import com.krayapp.duopress.picker.PickerSelection

/** Выбирает приложение для AI Next Up, сохраняя поиск в родительской ViewModel. */
@Composable
internal fun AssistantAppPickerScreen(
    viewModel: AssistantActionViewModel,
    isActive: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val canPick = state.selection != PickerSelection.Saving && !state.selectionComplete
    val currentPackage = PrefsHelper.appPackageOf(state.actionId) ?: state.actionId

    Column(modifier.fillMaxSize().imePadding()) {
        PickerSearchField(state.query, stringResource(R.string.picker_search_hint)) {
            viewModel.onIntent(AssistantActionIntent.Search(it))
        }
        if (state.selection == PickerSelection.Failed) {
            PickerMessage(stringResource(R.string.assistant_action_failed))
        }
        when {
            state.loadingApps -> PickerMessage(stringResource(R.string.picker_loading_apps))
            state.appsFailed -> PickerMessage(
                stringResource(R.string.picker_apps_failed),
                onRetry = { viewModel.onIntent(AssistantActionIntent.ReloadApps) },
            )
            state.filteringApps -> PickerMessage(stringResource(R.string.picker_filtering_apps))
            else -> AppSearchList(
                entries = state.visibleApps,
                onPicked = { packageName ->
                    if (isActive()) viewModel.onIntent(AssistantActionIntent.PickApp(packageName, state.query))
                },
                modifier = Modifier.weight(1f),
                loadIcon = viewModel::icon,
                enabled = canPick,
                selectedPackage = currentPackage.takeIf { state.handlerEnabled == true },
            )
        }
    }
}
