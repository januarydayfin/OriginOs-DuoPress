package com.krayapp.duopress.platform

/** Контролируемое состояние компонента без изменения реального PackageManager. */
class FakeAssistantHistoryControl : AssistantHistoryControl {
    var enabled: Boolean = false
    var ignoreToggle: Boolean = false
    var failToggle: Boolean = false
    val requestedStates = mutableListOf<Boolean>()

    override fun isEnabled(): Boolean = enabled

    override fun setEnabled(enabled: Boolean): Boolean {
        requestedStates += enabled
        if (failToggle) throw IllegalStateException("Component toggle failed")
        if (!ignoreToggle) this.enabled = enabled
        return this.enabled
    }
}
