package com.krayapp.duopress.actions

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.krayapp.duopress.R
import com.krayapp.duopress.platform.HandlerRouting
import com.krayapp.duopress.platform.HandlerSnapshot
import com.krayapp.duopress.platform.HandlerStatus
import com.krayapp.duopress.platform.SwipeRoute
import com.krayapp.duopress.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HandlerSetupDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun dialogShowsSharedRouteContentAndImmediateClose() {
        compose.setContent {
            AppTheme { HandlerSetupDialog(dialogState(), onIntent = {}, onClose = {}) }
        }

        text(R.string.card_handler_title).assertIsDisplayed()
        text(R.string.handler_route_wallet).assertIsDisplayed()
        text(R.string.handler_route_base_app).assertIsDisplayed()
        text(R.string.handler_route_hint).assertIsDisplayed()
        text(R.string.actions_platform_launch_failed).assertIsDisplayed()
        text(R.string.btn_close).assertIsEnabled()
    }

    @Test
    fun configureButtonUsesActionsIntent() {
        val intents = mutableListOf<ActionsIntent>()
        compose.setContent {
            AppTheme { HandlerSetupDialog(dialogState(), onIntent = intents::add, onClose = {}) }
        }

        text(R.string.actions_configure_handler).performClick()

        assertEquals(listOf(ActionsIntent.ResolveHandler(SwipeRoute.Wallet)), intents)
    }

    @Test
    fun closeReturnsCheckboxStateWithoutDelay() {
        val visible = mutableStateOf(true)
        val closes = mutableListOf<Boolean>()
        compose.setContent {
            AppTheme {
                if (visible.value) {
                    HandlerSetupDialog(dialogState(), onIntent = {}, onClose = {
                        closes += it
                        visible.value = false
                    })
                }
            }
        }

        text(R.string.btn_close).assertIsEnabled().performClick()
        assertEquals(listOf(false), closes)

        compose.runOnIdle { visible.value = true }
        text(R.string.vendor_warning_opt_out).performClick()
        text(R.string.btn_close).assertIsEnabled().performClick()
        assertEquals(listOf(false, true), closes)
    }

    private fun text(label: Int) = compose.onNodeWithText(compose.activity.getString(label))

    private fun dialogState() = ActionsState(
        handler = HandlerRouting(
            wallet = HandlerSnapshot(HandlerStatus.NoSpecificHandler, emptyList()),
            baseApp = HandlerSnapshot(HandlerStatus.ThisApp, emptyList()),
        ),
        platformLaunchFailed = true,
    )
}
