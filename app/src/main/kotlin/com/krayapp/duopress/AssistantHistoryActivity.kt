package com.krayapp.duopress

import android.app.Activity
import android.os.Bundle
import com.krayapp.duopress.platform.openNotificationHistory

/** Точка входа для кнопки ассистента в шторке, не связанная с двойным нажатием. */
class AssistantHistoryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val opened = openNotificationHistory(this)
        PrefsHelper.saveTriggerLog(
            this,
            intent,
            "android.settings.NOTIFICATION_HISTORY",
            getString(if (opened) R.string.log_history_opened else R.string.log_history_failed),
        )
        finish()
    }
}
