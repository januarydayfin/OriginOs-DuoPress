package com.krayapp.duopress.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.krayapp.duopress.R

/**
 * Показывает флажок постоянного отказа от диалога с доступной областью нажатия и отступами.
 *
 * @param checked текущее значение флажка.
 * @param onCheckedChange передаёт новое значение после нажатия на любую часть строки.
 * @param modifier модификатор внешнего расположения строки.
 */
@Composable
internal fun DoNotShowAgainRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Checkbox) { onCheckedChange(it) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.testTag("do_not_show_again_checkbox"),
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.vendor_warning_opt_out))
    }
}
