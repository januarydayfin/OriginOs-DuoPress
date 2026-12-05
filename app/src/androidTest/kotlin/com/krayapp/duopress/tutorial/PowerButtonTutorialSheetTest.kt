package com.krayapp.duopress.tutorial

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.krayapp.duopress.R
import com.krayapp.duopress.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PowerButtonTutorialSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun globalTutorialIsInitialPageAndOpensSettings() {
        var settingsOpens = 0
        showSheet(onOpenSettings = { settingsOpens++ })

        compose.onNodeWithText(text(R.string.tutorial_global_step_1)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.tutorial_tab_global)).assertIsSelected()
        assertCurrentPage("global", 0)
        compose.onNodeWithText(text(R.string.tutorial_open_settings)).performClick()
        assertEquals(1, settingsOpens)
    }

    @Test
    fun chineseTutorialOpensWalletFromFirstPage() {
        var walletOpens = 0
        showContent(onOpenVivoWallet = { walletOpens++ })

        selectTab(R.string.tutorial_tab_chinese)
        compose.onNodeWithText(text(R.string.tutorial_chinese_step_1)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.tutorial_open_vivo_wallet)).performClick()
        assertEquals(1, walletOpens)
    }

    @Test
    fun closeButtonInvokesDismiss() {
        var dismissals = 0
        showSheet(onDismiss = { dismissals++ })

        compose.onNodeWithContentDescription(text(R.string.btn_close)).performClick()

        compose.waitUntil(5_000) { dismissals == 1 }
        assertEquals(1, dismissals)
    }

    @Test
    fun pagerPositionsSurviveTabChanges() {
        showContent()

        swipeToNextPage()
        compose.onNodeWithText(text(R.string.tutorial_global_step_2)).assertIsDisplayed()
        selectTab(R.string.tutorial_tab_chinese)
        compose.onNodeWithText(text(R.string.tutorial_chinese_step_1)).assertIsDisplayed()
        assertCurrentPage("chinese", 0)
        selectTab(R.string.tutorial_tab_global)

        compose.onNodeWithText(text(R.string.tutorial_global_step_2)).assertIsDisplayed()
        assertCurrentPage("global", 1)
    }

    @Test
    fun globalPagesSwipeAndUpdateIndicatorsWithoutChangingTab() {
        showContent()

        swipeToNextPage()
        compose.onNodeWithText(text(R.string.tutorial_global_step_2)).assertIsDisplayed()
        assertCurrentPage("global", 1)
        swipeToNextPage()
        compose.onNodeWithText(text(R.string.tutorial_global_step_3)).assertIsDisplayed()
        assertCurrentPage("global", 2)
        compose.onNodeWithText(text(R.string.tutorial_tab_global)).assertIsSelected()
    }

    @Test
    fun chinesePagesSwipeAndUpdateIndicatorsWithoutChangingTab() {
        showContent()
        selectTab(R.string.tutorial_tab_chinese)

        swipeToNextPage()
        compose.onNodeWithText(text(R.string.tutorial_chinese_step_2)).assertIsDisplayed()
        assertCurrentPage("chinese", 1)
        swipeToNextPage()
        compose.onNodeWithText(text(R.string.tutorial_chinese_step_3)).assertIsDisplayed()
        assertCurrentPage("chinese", 2)
        compose.onNodeWithText(text(R.string.tutorial_tab_chinese)).assertIsSelected()
    }

    @Test
    fun actionAndCloseButtonsHaveAccessibleTouchTargets() {
        showContent()
        val close = compose.onNodeWithContentDescription(text(R.string.btn_close))
        close.assertHasClickAction().assertHeightIsAtLeast(48.dp)
        listOf(R.string.tutorial_tab_global, R.string.tutorial_tab_chinese).forEach { label ->
            compose.onNode(hasText(text(label)) and hasClickAction()).assertHeightIsAtLeast(48.dp)
        }
        compose.onNode(hasText(text(R.string.tutorial_open_settings)) and hasClickAction())
            .assertHeightIsAtLeast(48.dp)

        selectTab(R.string.tutorial_tab_chinese)
        compose.onNode(hasText(text(R.string.tutorial_open_vivo_wallet)) and hasClickAction())
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun tabsUseReverieCapsuleStyle() {
        val scheme = lightColorScheme()
        compose.setContent {
            MaterialTheme(colorScheme = scheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = scheme.surface) {
                    PowerButtonTutorialContent({}, {}, {}, Modifier.fillMaxSize())
                }
            }
        }

        assertTabLabelsAreCentered()
        assertTabBackgrounds(scheme.primary.toArgb(), scheme.surfaceContainer.toArgb())
        selectTab(R.string.tutorial_tab_chinese)
        assertTabLabelsAreCentered()
        assertTabBackgrounds(scheme.surfaceContainer.toArgb(), scheme.primary.toArgb())
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun topBarUsesBottomSheetContainerColor() {
        val scheme = lightColorScheme()
        var sheetColor = Color.Unspecified
        compose.setContent {
            MaterialTheme(colorScheme = scheme) {
                sheetColor = BottomSheetDefaults.ContainerColor
                Surface(modifier = Modifier.fillMaxSize(), color = sheetColor) {
                    PowerButtonTutorialContent({}, {}, {}, Modifier.fillMaxSize())
                }
            }
        }

        val title = compose.onNodeWithText(text(R.string.tutorial_title)).fetchSemanticsNode().boundsInRoot
        val density = compose.activity.resources.displayMetrics.density
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val background = pixels[(title.left - 8 * density).toInt(), title.center.y.toInt()].toArgb()
        assertEquals("The top bar must match the bottom sheet background", sheetColor.toArgb(), background)
    }

    @Test
    fun tabBarHasEightDpSpacingBeforePageContent() {
        showContent()

        val tab = compose.onNode(hasText(text(R.string.tutorial_tab_global)) and hasClickAction())
            .getUnclippedBoundsInRoot()
        val step = compose.onNodeWithText(text(R.string.tutorial_global_step_1)).getUnclippedBoundsInRoot()
        assertEquals(
            "The page content must start 8dp below the tab bar",
            8f,
            (step.top - tab.bottom).value,
            0.5f,
        )
    }

    @Test
    fun pageContentFitsWithoutVerticalScrollingAtLargeFont() {
        showContent(
            modifier = Modifier.fillMaxWidth().height(480.dp),
            fontScale = 2f,
        )

        val step = compose.onNodeWithText(text(R.string.tutorial_global_step_1))
        val initialStepTop = step.getUnclippedBoundsInRoot().top.value
        compose.onNodeWithTag("tutorial_page_global_0").performTouchInput { swipeUp() }
        assertEquals(
            "The page must not move after a vertical swipe",
            initialStepTop,
            step.getUnclippedBoundsInRoot().top.value,
            1f,
        )

        step.assertIsDisplayed()
        compose.onNodeWithText(text(R.string.tutorial_open_settings)).assertIsDisplayed()
        val image = compose.onNodeWithTag("tutorial_image_global_0").assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val pager = compose.onNodeWithTag("tutorial_pager").getUnclippedBoundsInRoot()
        assertTrue("The image must start inside the pager", image.top >= pager.top)
        assertTrue("The image must end inside the pager", image.bottom <= pager.bottom)
        repeat(3) { page ->
            compose.onNodeWithTag("tutorial_page_indicator_global_$page").assertIsDisplayed()
        }
    }

    @Test
    fun tutorialTitleDoesNotOverlapTabsAtLargeFont() {
        showContent(modifier = Modifier.fillMaxWidth().height(480.dp), fontScale = 2f)

        val title = compose.onNodeWithText(text(R.string.tutorial_title)).assertIsDisplayed().fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(title.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        assertEquals("The title must stay on one line at large font", 1, layouts.single().lineCount)
        val firstTab = compose.onNodeWithText(text(R.string.tutorial_tab_global)).fetchSemanticsNode().boundsInRoot
        assertTrue("The title must not overlap the tabs", title.boundsInRoot.bottom <= firstTab.top)
    }

    @Test
    fun tutorialImageFitsRemainingPageSpace() {
        showContent(modifier = Modifier.fillMaxWidth().height(480.dp))
        selectTab(R.string.tutorial_tab_chinese)

        val pager = compose.onNodeWithTag("tutorial_pager").getUnclippedBoundsInRoot()
        val action = compose.onNodeWithText(text(R.string.tutorial_open_vivo_wallet))
            .getUnclippedBoundsInRoot()
        val image = compose.onNodeWithTag("tutorial_image_chinese_0").assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue("The image must remain below the action", image.top >= action.bottom)
        assertTrue("The image must fit within the left pager edge", image.left >= pager.left)
        assertTrue("The image must fit within the right pager edge", image.right <= pager.right)
        assertTrue("The image must fit within the remaining pager height", image.bottom <= pager.bottom)
    }

    private fun showSheet(
        onDismiss: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onOpenVivoWallet: () -> Unit = {},
    ) {
        compose.setContent {
            AppTheme {
                PowerButtonTutorialSheet(onDismiss, onOpenSettings, onOpenVivoWallet)
            }
        }
    }

    private fun showContent(
        modifier: Modifier = Modifier,
        fontScale: Float = 1f,
        onDismiss: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onOpenVivoWallet: () -> Unit = {},
    ) {
        compose.setContent {
            AppTheme {
                val currentDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(currentDensity.density, fontScale),
                ) {
                    PowerButtonTutorialContent(onDismiss, onOpenSettings, onOpenVivoWallet, modifier)
                }
            }
        }
    }

    private fun assertTabLabelsAreCentered() {
        listOf(R.string.tutorial_tab_global, R.string.tutorial_tab_chinese).forEach { label ->
            val tab = compose.onNode(hasText(text(label)) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            val textBounds = compose.onNodeWithText(text(label), useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            assertEquals("The tab label must stay centered without an icon", tab.center.x, textBounds.center.x, 1f)
        }
    }

    private fun assertTabBackgrounds(globalColor: Int, chineseColor: Int) {
        val density = compose.activity.resources.displayMetrics.density
        val inset = 24 * density
        val global = compose.onNode(hasText(text(R.string.tutorial_tab_global)) and hasClickAction())
            .fetchSemanticsNode().boundsInRoot
        val chinese = compose.onNode(hasText(text(R.string.tutorial_tab_chinese)) and hasClickAction())
            .fetchSemanticsNode().boundsInRoot
        val pixels = compose.onRoot().captureToImage().toPixelMap()

        assertEquals(
            "The Global tab must use the expected capsule background",
            globalColor,
            pixels[(global.left + inset).toInt(), global.center.y.toInt()].toArgb(),
        )
        assertEquals(
            "The Chinese tab must use the expected capsule background",
            chineseColor,
            pixels[(chinese.left + inset).toInt(), chinese.center.y.toInt()].toArgb(),
        )
    }

    private fun selectTab(@StringRes label: Int) {
        compose.onNodeWithText(text(label)).performClick()
    }

    private fun swipeToNextPage() {
        compose.onNodeWithTag("tutorial_pager").performTouchInput { swipeLeft() }
    }

    private fun assertCurrentPage(region: String, page: Int) {
        compose.onNodeWithTag("tutorial_page_indicator_${region}_$page").assertIsSelected()
    }

    private fun text(@StringRes value: Int): String = compose.activity.resources.getString(value)
}
