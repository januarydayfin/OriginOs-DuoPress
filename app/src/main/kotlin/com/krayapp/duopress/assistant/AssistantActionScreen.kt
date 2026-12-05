package com.krayapp.duopress.assistant

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.krayapp.duopress.PrefsHelper
import com.krayapp.duopress.R
import com.krayapp.duopress.ShortcutAction
import com.krayapp.duopress.picker.PickerMessage
import com.krayapp.duopress.picker.PickerSelection
import com.krayapp.duopress.picker.PickerTileRow
import com.krayapp.duopress.ui.common.ActionTile
import com.krayapp.duopress.ui.common.ShortcutActionTile
import com.krayapp.duopress.ui.theme.AppTheme

/** Показывает выбор действия кнопки AI Next Up с состоянием из отдельной ViewModel. */
@Composable
fun AssistantActionScreen(
    viewModel: AssistantActionViewModel,
    onOpenApps: () -> Unit,
    onOpenShortcuts: () -> Unit,
    shizukuInstalled: Boolean?,
    onOpenShizukuStore: () -> Boolean,
    isActive: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AssistantActionContent(
        state = state,
        onIntent = { if (isActive()) viewModel.onIntent(it) },
        onOpenApps = onOpenApps,
        onOpenShortcuts = onOpenShortcuts,
        shizukuInstalled = shizukuInstalled,
        onOpenShizukuStore = onOpenShizukuStore,
        modifier = modifier,
    )
}

/**
 * Отображает состояние выбора AI Next Up и передаёт действия пользователя без обращения к платформе напрямую.
 *
 * @param state текущий сохранённый ID, состояние обработчика, поиск и стадия подтверждения.
 * @param onIntent обработчик выбора плитки, ручного ввода и возврата штатного AI Next Up.
 * @param onOpenApps открывает вложенный список установленных приложений.
 * @param onOpenShortcuts открывает вложенный список доступных ярлыков.
 * @param shizukuInstalled наличие Shizuku; `null`, пока проверка ещё идёт.
 * @param onOpenShizukuStore открывает страницу установки Shizuku и сообщает, удалось ли это.
 * @param modifier модификатор прокручиваемого корня экрана.
 */
@Composable
internal fun AssistantActionContent(
    state: AssistantActionState,
    onIntent: (AssistantActionIntent) -> Unit,
    onOpenApps: () -> Unit,
    onOpenShortcuts: () -> Unit,
    shizukuInstalled: Boolean?,
    onOpenShizukuStore: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val canPick = state.selection != PickerSelection.Saving && !state.selectionComplete
    val actionId = state.actionId
    val enabled = state.handlerEnabled == true
    val shortcutSelected = enabled && ShortcutAction.isAction(actionId)
    val appSelected = enabled && actionId.isNotBlank() &&
        !actionId.startsWith(PrefsHelper.SPECIAL_PREFIX) && !shortcutSelected
    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("hint") {
            Text(
                text = stringResource(R.string.assistant_picker_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        item("categories") {
            PickerTileRow {
                ActionTile(
                    label = R.string.picker_section_apps,
                    icon = R.drawable.ic_action_app,
                    modifier = Modifier.weight(1f),
                    enabled = canPick,
                    opensPicker = true,
                    selected = appSelected,
                    onClick = onOpenApps,
                )
                ShortcutActionTile(
                    modifier = Modifier.weight(1f),
                    enabled = canPick,
                    installed = shizukuInstalled,
                    selected = shortcutSelected,
                    onOpenShortcuts = onOpenShortcuts,
                    onOpenStore = onOpenShizukuStore,
                )
            }
        }
        item("presets") {
            PickerTileRow {
                ActionTile(
                    label = R.string.name_menu,
                    icon = R.drawable.ic_action_menu,
                    modifier = Modifier.weight(1f),
                    enabled = canPick,
                    selected = enabled && actionId == PrefsHelper.SPECIAL_MENU,
                    onClick = { onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.Menu)) },
                )
                ActionTile(
                    label = R.string.name_notification_history,
                    icon = R.drawable.ic_action_log,
                    modifier = Modifier.weight(1f),
                    enabled = canPick,
                    selected = enabled && actionId == PrefsHelper.SPECIAL_NOTIFICATION_HISTORY,
                    onClick = {
                        onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.NotificationHistory))
                    },
                )
            }
        }
        item("system") {
            PickerTileRow {
                ActionTile(
                    label = R.string.ai_next_up,
                    icon = R.drawable.ic_action_assistant,
                    modifier = Modifier.weight(1f),
                    enabled = canPick,
                    selected = state.handlerEnabled == false,
                    onClick = { onIntent(AssistantActionIntent.UseAiNextUp) },
                )
                Spacer(Modifier.weight(1f))
            }
        }
        if (state.selection == PickerSelection.Failed) item("saveError") {
            PickerMessage(stringResource(R.string.assistant_action_failed))
        }
        item("manual") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    stringResource(R.string.picker_manual_title),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedTextField(
                    value = state.manualPackage,
                    onValueChange = { onIntent(AssistantActionIntent.ChangeManualPackage(it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.picker_manual_package_hint)) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                    singleLine = true,
                )
                Button(
                    onClick = { onIntent(AssistantActionIntent.PickManualPackage) },
                    enabled = canPick && state.manualPackage.isNotBlank(),
                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.picker_manual_confirm))
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AssistantActionPreview() {
    AppTheme {
        AssistantActionContent(
            AssistantActionState(handlerEnabled = false),
            onIntent = {},
            onOpenApps = {},
            onOpenShortcuts = {},
            shizukuInstalled = true,
            onOpenShizukuStore = { false },
        )
    }
}
