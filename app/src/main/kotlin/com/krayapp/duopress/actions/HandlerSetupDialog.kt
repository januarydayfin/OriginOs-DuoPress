package com.krayapp.duopress.actions

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.krayapp.duopress.R
import com.krayapp.duopress.ui.common.DoNotShowAgainRow

/**
 * Предлагает назначить маршруты через тот же state и команды, что экран «Действия».
 *
 * @param state актуальные статусы маршрутов и доступность платформенных команд.
 * @param onIntent передаёт выбранную пользователем настройку в общий сценарий «Действия».
 * @param onClose возвращает итоговое значение флажка «Не показывать снова» при немедленном закрытии.
 */
@Composable
internal fun HandlerSetupDialog(
    state: ActionsState,
    onIntent: (ActionsIntent) -> Unit,
    onClose: (doNotShowAgain: Boolean) -> Unit,
) {
    var doNotShowAgain by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.card_handler_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HandlerRoutesContent(state, onIntent)
                DoNotShowAgainRow(doNotShowAgain, onCheckedChange = { doNotShowAgain = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onClose(doNotShowAgain) }) {
                Text(stringResource(R.string.btn_close))
            }
        },
    )
}
