package com.krayapp.duopress.platform

import android.content.Intent
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TutorialLauncherTest {
    @Test
    fun settingsIntentUsesAndroidSettingsAction() {
        assertEquals(Settings.ACTION_SETTINGS, tutorialSettingsIntent().action)
    }

    @Test
    fun installedVivoWalletLaunchesWithoutSearch() {
        val wallet = Intent(Intent.ACTION_MAIN).setPackage("com.vivo.wallet")
        val attempts = mutableListOf<Intent>()

        assertTrue(openVivoWalletOrSearch({ wallet }, { attempts += it; true }))

        assertEquals(1, attempts.size)
        assertEquals(Intent.ACTION_MAIN, attempts.single().action)
        assertEquals("com.vivo.wallet", attempts.single().`package`)
    }

    @Test
    fun missingVivoWalletFallsBackToGoogleSearch() {
        val attempts = mutableListOf<Intent>()

        assertTrue(openVivoWalletOrSearch({ null }, { attempts += it; true }))

        assertEquals(1, attempts.size)
        assertEquals(Intent.ACTION_VIEW, attempts.single().action)
        assertEquals(SEARCH_URL, attempts.single().dataString)
    }

    @Test
    fun failedVivoWalletLaunchFallsBackToGoogleSearch() {
        val wallet = Intent(Intent.ACTION_MAIN).setPackage("com.vivo.wallet")
        val attempts = mutableListOf<Intent>()

        assertTrue(openVivoWalletOrSearch({ wallet }, { intent ->
            attempts += intent
            attempts.size == 2
        }))

        assertEquals(listOf(Intent.ACTION_MAIN, Intent.ACTION_VIEW), attempts.map(Intent::getAction))
        assertEquals(SEARCH_URL, attempts.last().dataString)
    }

    @Test
    fun failedSearchReturnsFalse() {
        val attempts = mutableListOf<Intent>()

        assertFalse(openVivoWalletOrSearch({ null }, { attempts += it; false }))

        assertEquals(SEARCH_URL, attempts.single().dataString)
    }

    private companion object {
        const val SEARCH_URL = "https://www.google.com/search?q=vivo%20%E9%92%B1%E5%8C%85%20apk%20download"
    }
}
