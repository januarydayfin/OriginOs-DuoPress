package com.krayapp.duopress.menu

import org.junit.Assert.assertEquals
import org.junit.Test

class MenuSelectionTest {
    @Test
    fun shortcutDelaysCloseAndDispatchesOnlyOnce() {
        val host = FakeHost()
        val id = "shortcut:pkg:home:Home"
        host.menu.select(id)
        host.menu.select(id)
        host.menu.onHidden()
        assertEquals(listOf("dispatch:$id"), host.events)

        host.shortcutComplete?.invoke() ?: error("No shortcut in flight")
        host.menu.onHidden()
        host.menu.onHidden()
        assertEquals(listOf("dispatch:$id", "close", "finish"), host.events)
    }

    @Test
    fun immediateActionDispatchesBeforeClosingAndOnlyOnce() {
        val host = FakeHost()
        host.menu.select("app:org.example.app")
        host.menu.select("special:camera")
        host.menu.onHidden()

        assertEquals(listOf("run:app:org.example.app", "close", "finish"), host.events)
    }

    @Test
    fun dismissalPreventsLateSelection() {
        val host = FakeHost()
        host.menu.dismiss()
        host.menu.select("special:camera")
        host.menu.onHidden()

        assertEquals(listOf("close", "finish"), host.events)
    }

    @Test
    fun circleToSearchClosesTheMenuBeforeDispatch() {
        val host = FakeHost()
        host.menu.select("special:circle_to_search")
        host.menu.select("special:circle_to_search")
        host.menu.onHidden()
        assertEquals(listOf("close", "finish"), host.events)

        host.menu.onWindowDetached()
        host.menu.onWindowDetached()
        requireNotNull(host.scheduled).invoke()
        assertEquals(listOf("close", "finish", "schedule:550", "run:special:circle_to_search"), host.events)
    }

    private class FakeHost {
        val events = mutableListOf<String>()
        var shortcutComplete: (() -> Unit)? = null
        var scheduled: (() -> Unit)? = null
        val menu = MenuSelection(
            nowMs = { 0L },
            scheduleAt = { deadline, task ->
                events += "schedule:$deadline"
                scheduled = task
            },
            close = { events += "close" },
            finish = { events += "finish" },
            dispatch = { id, complete ->
                if (id.startsWith("shortcut:")) {
                    events += "dispatch:$id"
                    shortcutComplete = complete
                } else {
                    events += "run:$id"
                    complete()
                }
            },
            dispatchCircleToSearch = { events += "run:special:circle_to_search" },
        )
    }
}
