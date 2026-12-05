package com.krayapp.duopress.assistant

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.krayapp.duopress.PrefsHelper
import com.krayapp.duopress.R
import com.krayapp.duopress.picker.PickerSelection
import com.krayapp.duopress.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistantActionScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun assistantPickerExplainsShadeAndShowsOnlySupportedTiles() {
        val state = mutableStateOf(AssistantActionState(handlerEnabled = false))
        compose.setContent {
            AppTheme {
                AssistantActionContent(state.value, onIntent = {}, onOpenApps = {}, onOpenShortcuts = {},
                    shizukuInstalled = true, onOpenShizukuStore = { false })
            }
        }
        val resources = compose.activity.resources
        compose.onNodeWithText(resources.getString(R.string.assistant_picker_hint)).assertIsDisplayed()
        for (label in listOf(
            R.string.picker_section_apps,
            R.string.name_shortcuts,
            R.string.name_menu,
            R.string.name_notification_history,
            R.string.ai_next_up,
        )) {
            val matcher = hasText(resources.getString(label)) and hasClickAction()
            scrollTo(matcher).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
        scrollTo(hasText(resources.getString(R.string.ai_next_up)) and hasClickAction()).assertIsSelected()
        compose.onNode(
            hasText(resources.getString(R.string.name_notification_history)) and hasClickAction() and isSelected(),
        ).assertDoesNotExist()
        for (label in listOf(R.string.name_torch, R.string.name_camera, R.string.name_vpn, R.string.name_circle_to_search)) {
            compose.onNodeWithText(resources.getString(label)).assertDoesNotExist()
        }
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertDoesNotExist()
    }

    @Test
    fun enabledAssistantHighlightsSavedActionInsteadOfAiNextUp() {
        compose.setContent {
            AppTheme {
                AssistantActionContent(
                    AssistantActionState(
                        actionId = PrefsHelper.SPECIAL_NOTIFICATION_HISTORY,
                        handlerEnabled = true,
                    ),
                    onIntent = {}, onOpenApps = {}, onOpenShortcuts = {},
                    shizukuInstalled = true, onOpenShizukuStore = { false },
                )
            }
        }
        val resources = compose.activity.resources
        scrollTo(hasText(resources.getString(R.string.name_notification_history)) and hasClickAction()).assertIsSelected()
        compose.onNode(
            hasText(resources.getString(R.string.ai_next_up)) and hasClickAction() and isSelected(),
        ).assertDoesNotExist()
    }

    @Test
    fun assistantPickerEmitsSelectionNavigationAndManualIntents() {
        val state = mutableStateOf(AssistantActionState(handlerEnabled = false))
        val intents = mutableListOf<AssistantActionIntent>()
        var appsOpened = 0
        var shortcutsOpened = 0
        compose.setContent {
            AppTheme {
                AssistantActionContent(
                    state.value,
                    onIntent = { intents += it },
                    onOpenApps = { appsOpened++ },
                    onOpenShortcuts = { shortcutsOpened++ },
                    shizukuInstalled = true,
                    onOpenShizukuStore = { false },
                )
            }
        }
        val resources = compose.activity.resources
        scrollTo(hasText(resources.getString(R.string.picker_section_apps)) and hasClickAction()).performClick()
        scrollTo(hasText(resources.getString(R.string.name_shortcuts)) and hasClickAction()).performClick()
        scrollTo(hasText(resources.getString(R.string.name_menu)) and hasClickAction()).performClick()
        scrollTo(hasText(resources.getString(R.string.name_notification_history)) and hasClickAction()).performClick()
        scrollTo(hasText(resources.getString(R.string.ai_next_up)) and hasClickAction()).performClick()
        val manual = hasSetTextAction() and hasText(resources.getString(R.string.picker_manual_package_hint))
        scrollTo(manual).performTextInput("org.example.manual")

        assertEquals(1, appsOpened)
        assertEquals(1, shortcutsOpened)
        assertEquals(
            listOf(
                AssistantActionIntent.PickPreset(AssistantActionPreset.Menu),
                AssistantActionIntent.PickPreset(AssistantActionPreset.NotificationHistory),
                AssistantActionIntent.UseAiNextUp,
                AssistantActionIntent.ChangeManualPackage("org.example.manual"),
            ),
            intents,
        )

        compose.runOnIdle { state.value = state.value.copy(selection = PickerSelection.Failed) }
        scrollTo(hasText(resources.getString(R.string.assistant_action_failed))).assertIsDisplayed()
    }

    private fun scrollTo(matcher: SemanticsMatcher) = compose.onNode(hasScrollAction())
        .performScrollToNode(matcher)
        .let { compose.onNode(matcher) }
}
