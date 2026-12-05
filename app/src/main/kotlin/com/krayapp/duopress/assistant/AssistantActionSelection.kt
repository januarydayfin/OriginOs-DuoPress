package com.krayapp.duopress.assistant

import com.krayapp.duopress.data.SettingsChange
import com.krayapp.duopress.data.SettingsRepository
import com.krayapp.duopress.platform.AssistantHistoryControl

/** Сохраняет действие ассистента и подтверждает фактическое состояние его обработчика. */
class AssistantActionSelection(
    private val repository: SettingsRepository,
    private val handler: AssistantHistoryControl,
) {
    fun isEnabled(): Boolean = handler.isEnabled()

    /** Сохраняет действие даже если платформа отклонила включение; `false` запрещает завершить выбор. */
    fun select(id: String): Boolean {
        repository.update(SettingsChange.AssistantAction(id))
        return handler.setEnabled(true)
    }

    /** Возвращает управление AI Next Up, сохраняя последнее действие для повторного выбора. */
    fun disable(): Boolean = !handler.setEnabled(false)
}
