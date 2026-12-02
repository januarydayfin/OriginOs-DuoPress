package com.krayapp.duopress.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.krayapp.duopress.R

/**
 * Открывает выбор ярлыков или объясняет, как установить Shizuku.
 *
 * @param modifier положение и ширина плитки.
 * @param enabled разрешено ли взаимодействие с плиткой на текущем экране.
 * @param installed установлен ли Shizuku; `null`, пока идёт проверка.
 * @param selected относится ли сохранённое действие к категории ярлыков.
 * @param onOpenShortcuts открывает выбор ярлыков.
 * @param onOpenStore открывает страницу установки и сообщает, удалось ли это.
 */
@Composable
internal fun ShortcutActionTile(
    modifier: Modifier,
    enabled: Boolean,
    installed: Boolean?,
    selected: Boolean = false,
    onOpenShortcuts: () -> Unit,
    onOpenStore: () -> Boolean,
) = ShizukuActionTile(
    label = R.string.name_shortcuts,
    icon = R.drawable.ic_action_shortcut,
    modifier = modifier,
    enabled = enabled,
    available = installed,
    selected = selected,
    opensPicker = true,
    onAvailable = onOpenShortcuts,
    explanation = { onClose -> ShizukuInstallDialog(onClose, onOpenStore) },
)

/** Открывает пояснение о Shizuku, пока Circle to Search нельзя назначить или добавить. */
@Composable
internal fun CircleToSearchTile(
    modifier: Modifier,
    enabled: Boolean,
    installed: Boolean?,
    shizukuAccess: Boolean?,
    selected: Boolean = false,
    alreadyAdded: Boolean = false,
    onOpenStore: () -> Boolean,
    onOpenShortcuts: () -> Unit,
    onSelect: () -> Unit,
) = ShizukuActionTile(
    label = R.string.name_circle_to_search,
    icon = R.drawable.ic_action_search,
    modifier = modifier,
    enabled = enabled,
    available = if (installed == true) shizukuAccess else installed,
    selected = selected,
    alreadyAdded = alreadyAdded,
    onAvailable = onSelect,
    explanation = { onClose ->
        if (installed == false) {
            ShizukuInstallDialog(onClose, onOpenStore, message = R.string.circle_install_message)
        } else {
            AlertDialog(
                onDismissRequest = onClose,
                title = { Text(stringResource(R.string.shortcut_install_required)) },
                text = { Text(stringResource(R.string.circle_shizuku_access_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        onClose()
                        onOpenShortcuts()
                    }) {
                        Text(stringResource(R.string.circle_open_shortcuts))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onClose) { Text(stringResource(R.string.btn_close)) }
                },
            )
        }
    },
)

@Composable
private fun ShizukuActionTile(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    modifier: Modifier,
    enabled: Boolean,
    available: Boolean?,
    selected: Boolean = false,
    alreadyAdded: Boolean = false,
    opensPicker: Boolean = false,
    onAvailable: () -> Unit,
    explanation: @Composable (onClose: () -> Unit) -> Unit,
) {
    var showExplanation by rememberSaveable { mutableStateOf(false) }
    val unavailable = available == false
    // Уже добавленное действие можно нажать только ради пояснения о недоступности.
    val canTap = enabled && available != null && (unavailable || !alreadyAdded)
    val tileModifier = if (unavailable) {
        val requirement = stringResource(R.string.shortcut_install_required)
        val explain = stringResource(R.string.shortcut_install_explain)
        // Недоступен выбор действия, но «Узнать почему» остаётся доступно.
        modifier.semantics {
            role = Role.Button
            stateDescription = requirement
            onClick(label = explain, action = null)
        }
    } else {
        modifier
    }
    ActionTile(
        label = label,
        icon = icon,
        modifier = tileModifier,
        enabled = canTap,
        opensPicker = opensPicker && available == true,
        selected = selected,
        alreadyAdded = alreadyAdded,
        muted = unavailable,
        onClick = {
            when (available) {
                true -> onAvailable()
                false -> showExplanation = true
                null -> Unit
            }
        },
    )

    LaunchedEffect(available) {
        if (available == true) showExplanation = false
    }
    if (showExplanation && unavailable) {
        explanation { showExplanation = false }
    }
}

@Composable
private fun ShizukuInstallDialog(
    onClose: () -> Unit,
    onOpenStore: () -> Boolean,
    @StringRes message: Int = R.string.shortcut_install_message,
) {
    var openFailed by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.shortcut_install_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(message))
                if (openFailed) {
                    Text(
                        stringResource(R.string.shortcut_install_market_failed),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (onOpenStore()) onClose() else openFailed = true }) {
                Text(stringResource(R.string.shortcut_install_market))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.btn_close)) }
        },
    )
}
