package com.krayapp.duopress.assistant

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krayapp.duopress.R
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistantActionHelpTest {
    @Test
    fun assistantPickerExplainsNotificationShadeInBothLocales() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        for ((language, shade) in listOf("ru" to "шторке уведомлений", "en" to "notification shade")) {
            val configuration = Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            }
            val hint = app.createConfigurationContext(configuration)
                .getString(R.string.assistant_picker_hint)

            assertTrue("$language: $hint", hint.contains(shade, ignoreCase = true))
            assertTrue("$language: $hint", hint.contains("AI Next Up"))
            assertTrue("$language: $hint", hint.contains("DuoPress"))
        }
    }
}
