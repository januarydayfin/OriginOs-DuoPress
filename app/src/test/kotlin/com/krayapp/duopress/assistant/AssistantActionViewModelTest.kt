package com.krayapp.duopress.assistant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.krayapp.duopress.PrefsHelper
import com.krayapp.duopress.data.SettingsChange
import com.krayapp.duopress.picker.PickerSelection
import com.krayapp.duopress.picker.PickerViewModelTestFixture
import com.krayapp.duopress.platform.AppEntry
import com.krayapp.duopress.platform.AppScope
import com.krayapp.duopress.platform.FakeAssistantHistoryControl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantActionViewModelTest : PickerViewModelTestFixture() {
    private val handler = FakeAssistantHistoryControl()
    private val selection by lazy { AssistantActionSelection(repository, handler) }

    @Test
    fun menuSelectionPersistsAndEnablesBeforeCompletion() = runTest {
        val primaryTarget = repository.saved.value.targetId
        val model = model()
        runCurrent()

        model.onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.Menu))
        runCurrent()

        assertEquals(PrefsHelper.SPECIAL_MENU, repository.saved.value.assistantActionId)
        assertEquals(primaryTarget, repository.saved.value.targetId)
        assertEquals(listOf(SettingsChange.AssistantAction(PrefsHelper.SPECIAL_MENU)), repository.writes)
        assertTrue(handler.enabled)
        assertEquals(true, model.state.value.handlerEnabled)
        assertTrue(model.state.value.selectionComplete)
    }

    @Test
    fun historySelectionDoesNotChangePrimaryTarget() = runTest {
        val primaryTarget = repository.saved.value.targetId
        val model = model()
        runCurrent()

        model.onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.NotificationHistory))
        runCurrent()

        assertEquals(PrefsHelper.SPECIAL_NOTIFICATION_HISTORY, repository.saved.value.assistantActionId)
        assertEquals(primaryTarget, repository.saved.value.targetId)
        assertTrue(handler.enabled)
        assertTrue(model.state.value.selectionComplete)
    }

    @Test
    fun aiNextUpDisablesWithoutClearingSavedAction() = runTest {
        repository.saved.value = repository.saved.value.copy(assistantActionId = PrefsHelper.SPECIAL_MENU)
        handler.enabled = true
        val model = model()
        runCurrent()

        model.onIntent(AssistantActionIntent.UseAiNextUp)
        runCurrent()

        assertFalse(handler.enabled)
        assertEquals(false, model.state.value.handlerEnabled)
        assertEquals(PrefsHelper.SPECIAL_MENU, repository.saved.value.assistantActionId)
        assertTrue(repository.writes.isEmpty())
        assertTrue(model.state.value.selectionComplete)
    }

    @Test
    fun savedAssistantActionCanBeSelectedAgain() = runTest {
        repository.saved.value = repository.saved.value.copy(assistantActionId = PrefsHelper.SPECIAL_MENU)
        handler.enabled = false
        val model = model()
        runCurrent()

        model.onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.Menu))
        runCurrent()

        assertTrue(handler.enabled)
        assertEquals(PrefsHelper.SPECIAL_MENU, repository.saved.value.assistantActionId)
        assertTrue(model.state.value.selectionComplete)
    }

    @Test
    fun assistantEnableFailureKeepsPickerOpen() = runTest {
        handler.ignoreToggle = true
        val model = model()
        runCurrent()

        model.onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.NotificationHistory))
        runCurrent()

        assertEquals(PickerSelection.Failed, model.state.value.selection)
        assertFalse(model.state.value.selectionComplete)
        assertFalse(handler.enabled)
        assertEquals(false, model.state.value.handlerEnabled)

        handler.ignoreToggle = false
        model.onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.NotificationHistory))
        runCurrent()
        assertTrue(handler.enabled)
        assertTrue(model.state.value.selectionComplete)
    }

    @Test
    fun assistantDisableFailureKeepsPickerOpen() = runTest {
        repository.saved.value = repository.saved.value.copy(assistantActionId = PrefsHelper.SPECIAL_MENU)
        handler.enabled = true
        handler.ignoreToggle = true
        val model = model()
        runCurrent()

        model.onIntent(AssistantActionIntent.UseAiNextUp)
        runCurrent()

        assertEquals(PickerSelection.Failed, model.state.value.selection)
        assertFalse(model.state.value.selectionComplete)
        assertTrue(handler.enabled)
        assertEquals(true, model.state.value.handlerEnabled)
        assertEquals(PrefsHelper.SPECIAL_MENU, repository.saved.value.assistantActionId)
    }

    @Test
    fun assistantRejectsStaleAppSelection() = runTest {
        val alpha = AppEntry("com.alpha", "Alpha")
        val beta = AppEntry("com.beta", "Beta")
        catalog.entries = listOf(alpha, beta)
        val model = model()
        runCurrent()
        model.onIntent(AssistantActionIntent.Search("beta"))
        runCurrent()

        model.onIntent(AssistantActionIntent.PickApp("com.alpha", "beta"))
        model.onIntent(AssistantActionIntent.PickApp("com.beta", "older query"))
        runCurrent()

        assertEquals(PickerSelection.Idle, model.state.value.selection)
        assertTrue(repository.writes.isEmpty())
        assertFalse(handler.enabled)

        model.onIntent(AssistantActionIntent.PickApp("com.beta", "beta"))
        runCurrent()
        assertEquals("com.beta", repository.saved.value.assistantActionId)
        assertEquals(listOf(AppScope.Installed), catalog.scopes)
        assertTrue(handler.enabled)
        assertTrue(model.state.value.selectionComplete)
    }

    @Test
    fun manualPackageIsTrimmedAndEnablesHandler() = runTest {
        val model = model()
        runCurrent()

        model.onIntent(AssistantActionIntent.ChangeManualPackage(" \t org.example.manual \t"))
        model.onIntent(AssistantActionIntent.PickManualPackage)
        runCurrent()

        assertEquals("org.example.manual", repository.saved.value.assistantActionId)
        assertTrue(handler.enabled)
        assertTrue(model.state.value.selectionComplete)
    }

    @Test
    fun manualPackageRejectsActionIdSyntax() = runTest {
        val primaryTarget = repository.saved.value.targetId
        val model = model()
        runCurrent()
        val forbidden = listOf(
            "special:torch",
            "special:camera",
            "special:vpn",
            "special:circle_to_search",
            "special:menu",
            "special:notification_history",
            "shortcut:com.example.app:home:Home",
            "app:com.example.app",
        )

        for (id in forbidden) {
            model.onIntent(AssistantActionIntent.ChangeManualPackage(" \t $id \t"))
            model.onIntent(AssistantActionIntent.PickManualPackage)
            runCurrent()

            assertFalse("Unexpected completion for $id", model.state.value.selectionComplete)
            assertTrue("Unexpected write for $id", repository.writes.isEmpty())
            assertFalse("Unexpected enable for $id", handler.enabled)
            assertEquals(PrefsHelper.DEFAULT_ASSISTANT_ACTION, repository.saved.value.assistantActionId)
            assertEquals(primaryTarget, repository.saved.value.targetId)
        }
    }

    @Test
    fun recreatedPickerRestoresSearchAndManualDraft() = runTest {
        val example = AppEntry("com.example.app", "Example")
        catalog.entries = listOf(example, AppEntry("com.other", "Other"))
        val handle = SavedStateHandle()
        val original = model(handle)
        runCurrent()
        original.onIntent(AssistantActionIntent.Search("example"))
        original.onIntent(AssistantActionIntent.ChangeManualPackage("org.example.draft"))
        runCurrent()
        original.viewModelScope.cancel()

        val recreated = model(handle)
        runCurrent()

        assertEquals("example", recreated.state.value.query)
        assertEquals("org.example.draft", recreated.state.value.manualPackage)
        assertEquals(listOf(example), recreated.state.value.visibleApps)
        assertFalse(recreated.state.value.selectionComplete)
        assertTrue(repository.writes.isEmpty())
    }

    @Test
    fun selectionCompletionIsSingleShotAndRequiresActiveEntry() = runTest {
        val model = model()
        runCurrent()
        assertFalse(model.claimSelectionCompletion(isActiveEntry = true))

        model.onIntent(AssistantActionIntent.PickPreset(AssistantActionPreset.Menu))
        runCurrent()

        assertFalse(model.claimSelectionCompletion(isActiveEntry = false))
        assertTrue(model.claimSelectionCompletion(isActiveEntry = true))
        assertFalse(model.claimSelectionCompletion(isActiveEntry = true))
    }

    private fun model(handle: SavedStateHandle = SavedStateHandle()) = track(
        AssistantActionViewModel(repository, catalog, selection, dispatcher, handle),
    )
}
