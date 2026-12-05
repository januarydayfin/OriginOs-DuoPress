package com.krayapp.duopress

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Точка входа для кнопки ассистента в шторке, не связанная с двойным нажатием. */
class AssistantHistoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            ActionRunner.runAction(
                this@AssistantHistoryActivity,
                PrefsHelper.getAssistantAction(this@AssistantHistoryActivity),
                intent,
            )
            finish()
        }
    }
}
