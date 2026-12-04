package com.krayapp.duopress.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.krayapp.duopress.AssistantHistoryActivity

/** Управление отдельным обработчиком кнопки ассистента в шторке. */
interface AssistantHistoryControl {
    fun isEnabled(): Boolean
    fun setEnabled(enabled: Boolean): Boolean
}

class AndroidAssistantHistoryControl(context: Context) : AssistantHistoryControl {
    private val packageManager = context.applicationContext.packageManager
    private val component = ComponentName(context.applicationContext, AssistantHistoryActivity::class.java)

    override fun isEnabled(): Boolean =
        packageManager.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    override fun setEnabled(enabled: Boolean): Boolean {
        packageManager.setComponentEnabledSetting(
            component,
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        return isEnabled()
    }

    companion object {
        const val ACTION_VIVO_ASSISTANT = "vivo.intent.action.assistant.suggestionspace"
    }
}
