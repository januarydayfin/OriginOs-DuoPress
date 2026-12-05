package com.krayapp.duopress.ui.common

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.krayapp.duopress.R
import com.krayapp.duopress.ui.theme.AppTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DoNotShowAgainRowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun rowExposesCheckboxAndAccessibleTouchTarget() {
        compose.setContent {
            AppTheme { DoNotShowAgainRow(checked = false, onCheckedChange = {}) }
        }

        compose.onNode(checkboxRow).assertIsOff().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun clickingLabelTogglesCheckedState() {
        val checked = mutableStateOf(false)
        compose.setContent {
            AppTheme {
                DoNotShowAgainRow(checked = checked.value, onCheckedChange = { checked.value = it })
            }
        }

        label().performClick()

        compose.onNode(checkboxRow).assertIsOn()
    }

    @Test
    fun rowKeepsSpacingFromMessageAndLabel() {
        compose.setContent {
            AppTheme {
                Column {
                    Text("Message", Modifier.testTag("message"))
                    DoNotShowAgainRow(checked = false, onCheckedChange = {})
                }
            }
        }

        val message = compose.onNodeWithTag("message").getUnclippedBoundsInRoot()
        val checkbox = compose.onNodeWithTag("do_not_show_again_checkbox", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText(
            compose.activity.getString(R.string.vendor_warning_opt_out),
            useUnmergedTree = true,
        ).getUnclippedBoundsInRoot()

        assertTrue("Missing vertical spacing", checkbox.top - message.bottom >= 8.dp)
        assertTrue("Missing checkbox label spacing", label.left - checkbox.right >= 8.dp)
    }

    private fun label() = compose.onNodeWithText(compose.activity.getString(R.string.vendor_warning_opt_out))

    private val checkboxRow = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox) and hasClickAction()
}
