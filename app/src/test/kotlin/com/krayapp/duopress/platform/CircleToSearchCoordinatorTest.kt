package com.krayapp.duopress.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CircleToSearchCoordinatorTest {
    @Test
    fun fastPathAcceptsNullDefaultFlagsWithoutRepair() {
        val events = mutableListOf<String>()
        val outcome = runCircleToSearchWithAutoFix(
            readState = {
                AssistantSettingsState(
                    assistant = PREFERRED_GOOGLE_VOICE_SERVICE,
                    voiceInteractionService = PREFERRED_GOOGLE_VOICE_SERVICE,
                    assistStructureEnabled = null,
                    assistScreenshotEnabled = null,
                )
            },
            resolveGoogleComponent = {
                events.add("resolve")
                PREFERRED_GOOGLE_VOICE_SERVICE
            },
            applyFix = { events.add("fix:$it") },
            showSession = {
                events.add("show")
                true
            },
            sleepMs = { events.add("sleep:$it") },
        )

        assertEquals(CircleToSearchOutcome.Accepted, outcome)
        assertEquals(listOf("show"), events)
    }

    @Test
    fun repairsBeforeInvokeWhenVoiceServiceOrFlagsBroken() {
        val brokenStates = listOf(
            AssistantSettingsState("com.vivo.agent/.Service", "com.vivo.agent/.Service", "1", "1"),
            AssistantSettingsState(PREFERRED_GOOGLE_VOICE_SERVICE, null, "1", "1"),
            AssistantSettingsState(PREFERRED_GOOGLE_VOICE_SERVICE, PREFERRED_GOOGLE_VOICE_SERVICE, "0", "1"),
            AssistantSettingsState(PREFERRED_GOOGLE_VOICE_SERVICE, PREFERRED_GOOGLE_VOICE_SERVICE, "1", "0"),
        )

        for (initial in brokenStates) {
            val events = mutableListOf<String>()
            val responses = ArrayDeque(listOf(false, false, true))
            val outcome = runCircleToSearchWithAutoFix(
                readState = { initial },
                resolveGoogleComponent = { PREFERRED_GOOGLE_VOICE_SERVICE },
                applyFix = { events.add("fix:$it") },
                showSession = {
                    events.add("show")
                    responses.removeFirst()
                },
                sleepMs = { events.add("sleep:$it") },
            )

            assertEquals(CircleToSearchOutcome.RepairedAndAccepted, outcome)
            assertEquals(
                listOf(
                    "fix:$PREFERRED_GOOGLE_VOICE_SERVICE",
                    "sleep:250",
                    "show",
                    "sleep:250",
                    "show",
                    "sleep:250",
                    "show",
                ),
                events,
            )
        }
    }

    @Test
    fun repairsOnceWhenFastPathReturnsFalse() {
        val events = mutableListOf<String>()
        val responses = ArrayDeque(listOf(false, false, true))
        val outcome = runCircleToSearchWithAutoFix(
            readState = {
                AssistantSettingsState(
                    assistant = PREFERRED_GOOGLE_VOICE_SERVICE,
                    voiceInteractionService = PREFERRED_GOOGLE_VOICE_SERVICE,
                    assistStructureEnabled = "1",
                    assistScreenshotEnabled = "1",
                )
            },
            resolveGoogleComponent = { PREFERRED_GOOGLE_VOICE_SERVICE },
            applyFix = { events.add("fix:$it") },
            showSession = {
                events.add("show")
                responses.removeFirst()
            },
            sleepMs = { events.add("sleep:$it") },
        )

        assertEquals(CircleToSearchOutcome.RepairedAndAccepted, outcome)
        assertEquals(
            listOf("show", "fix:$PREFERRED_GOOGLE_VOICE_SERVICE", "sleep:250", "show", "sleep:250", "show"),
            events,
        )
    }

    @Test
    fun missingGoogleServiceDoesNotMutateSettings() {
        val events = mutableListOf<String>()
        val outcome = runCircleToSearchWithAutoFix(
            readState = {
                AssistantSettingsState("com.vivo.agent/.Service", "com.vivo.agent/.Service", "1", "1")
            },
            resolveGoogleComponent = { null },
            applyFix = { events.add("fix:$it") },
            showSession = {
                events.add("show")
                true
            },
            sleepMs = { events.add("sleep:$it") },
        )

        assertEquals(CircleToSearchOutcome.GoogleAssistantMissing, outcome)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun exhaustedRetriesReportFreshAssistantValue() {
        var currentAssistant = "com.vivo.agent/.Jovi"
        val sleeps = mutableListOf<Long>()
        var showCalls = 0

        val outcome = runCircleToSearchWithAutoFix(
            readState = {
                AssistantSettingsState(currentAssistant, currentAssistant, "1", "1")
            },
            resolveGoogleComponent = { PREFERRED_GOOGLE_VOICE_SERVICE },
            applyFix = { currentAssistant = "com.vivo.agent/.ResetByRom" },
            showSession = {
                showCalls++
                false
            },
            sleepMs = { sleeps.add(it) },
        )

        assertEquals(
            CircleToSearchOutcome.Rejected(currentAssistant = "com.vivo.agent/.ResetByRom", repaired = true),
            outcome,
        )
        assertEquals(5, showCalls)
        assertEquals(listOf(250L, 250L, 250L, 250L, 250L), sleeps)
    }

    @Test
    fun waitsBeforeFirstRetryAfterApplyFixToAvoidObserverRace() {
        val events = mutableListOf<String>()
        val outcome = runCircleToSearchWithAutoFix(
            readState = { AssistantSettingsState("com.vivo.agent/.Jovi", "com.vivo.agent/.Jovi", "1", "1") },
            resolveGoogleComponent = { PREFERRED_GOOGLE_VOICE_SERVICE },
            applyFix = { events.add("fix") },
            showSession = {
                events.add("show")
                true
            },
            sleepMs = { events.add("sleep:$it") },
        )

        assertEquals(CircleToSearchOutcome.RepairedAndAccepted, outcome)
        assertEquals(listOf("fix", "sleep:250", "show"), events)
    }

    @Test
    fun selectGoogleVoiceInteractionComponentPrefersGsaAndNormalizes() {
        assertEquals(
            PREFERRED_GOOGLE_VOICE_SERVICE,
            selectGoogleVoiceInteractionComponent(
                listOf(
                    "com.other/.Svc",
                    "$GOOGLE_APP_PACKAGE/.Other",
                    PREFERRED_GOOGLE_VOICE_SERVICE,
                ),
            ),
        )
        assertEquals(
            "$GOOGLE_APP_PACKAGE/$GOOGLE_APP_PACKAGE.CustomService",
            selectGoogleVoiceInteractionComponent(listOf("$GOOGLE_APP_PACKAGE/.CustomService")),
        )
        assertNull(selectGoogleVoiceInteractionComponent(emptyList()))
        assertNull(selectGoogleVoiceInteractionComponent(listOf("com.vivo.agent/.Jovi", "$GOOGLE_APP_PACKAGE/")))
    }

    @Test
    fun wireEncodingRoundTrip() {
        val cases = listOf(
            CircleToSearchOutcome.Accepted,
            CircleToSearchOutcome.RepairedAndAccepted,
            CircleToSearchOutcome.GoogleAssistantMissing,
            CircleToSearchOutcome.Rejected(currentAssistant = null, repaired = false),
            CircleToSearchOutcome.Rejected(currentAssistant = "com.vivo.agent/.Jovi", repaired = true),
        )
        for (case in cases) {
            assertEquals(case, decodeCircleToSearchOutcome(case.encodeWire()))
        }
        assertEquals(
            CircleToSearchOutcome.Rejected(currentAssistant = null, repaired = false),
            decodeCircleToSearchOutcome(null),
        )
        assertEquals(
            CircleToSearchOutcome.Rejected(currentAssistant = null, repaired = false),
            decodeCircleToSearchOutcome("unexpected:value"),
        )
    }

    @Test
    fun parseSecureSettingsListExtractsAssistantKeysAndTreatsMissingAsNull() {
        val output = """
            accessibility_enabled=0
            assist_screenshot_enabled=0
            assist_structure_enabled=0
            assistant=com.openai.chatgpt/com.openai.feature.assistant.impl.AssistantVoiceInteractionService
            voice_interaction_service=com.openai.chatgpt/com.openai.feature.assistant.impl.AssistantVoiceInteractionService
            other_key=value=with=equals
        """.trimIndent()

        assertEquals(
            AssistantSettingsState(
                assistant = "com.openai.chatgpt/com.openai.feature.assistant.impl.AssistantVoiceInteractionService",
                voiceInteractionService = "com.openai.chatgpt/com.openai.feature.assistant.impl.AssistantVoiceInteractionService",
                assistStructureEnabled = "0",
                assistScreenshotEnabled = "0",
            ),
            parseSecureSettingsList(output),
        )

        val partialOutput = """
            assistant=$PREFERRED_GOOGLE_VOICE_SERVICE
            voice_interaction_service=$PREFERRED_GOOGLE_VOICE_SERVICE
        """.trimIndent()
        assertEquals(
            AssistantSettingsState(
                assistant = PREFERRED_GOOGLE_VOICE_SERVICE,
                voiceInteractionService = PREFERRED_GOOGLE_VOICE_SERVICE,
                assistStructureEnabled = null,
                assistScreenshotEnabled = null,
            ),
            parseSecureSettingsList(partialOutput),
        )
    }

    @Test
    fun normalizeSettingsGetOutputConvertsLiteralNullAndBlankToNull() {
        assertNull(normalizeSettingsGetOutput(null))
        assertNull(normalizeSettingsGetOutput(""))
        assertNull(normalizeSettingsGetOutput("   \n"))
        assertNull(normalizeSettingsGetOutput("null\n"))
        assertEquals("0", normalizeSettingsGetOutput("0\n"))
        assertEquals(PREFERRED_GOOGLE_VOICE_SERVICE, normalizeSettingsGetOutput(" $PREFERRED_GOOGLE_VOICE_SERVICE \n"))
    }
}
