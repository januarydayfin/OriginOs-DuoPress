package com.krayapp.duopress.actions

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krayapp.duopress.R
import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistantHistoryHelpTest {
    @Test
    fun assistantHistoryHelpExplainsManualSelectionInBothLocales() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        for ((language, instruction, obsoleteLabel) in listOf(
            Triple("ru", "выберите DuoPress", "Экспериментально"),
            Triple("en", "choose DuoPress", "Experimental"),
        )) {
            val configuration = Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            }
            val hint = app.createConfigurationContext(configuration)
                .getString(R.string.actions_assistant_history_hint)
            assertTrue("$language: $hint", hint.contains(instruction, ignoreCase = true))
            assertFalse("$language: $hint", hint.contains(obsoleteLabel, ignoreCase = true))
        }
    }
}
