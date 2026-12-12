package com.krayapp.duopress.platform

internal const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
internal const val PREFERRED_GOOGLE_VOICE_SERVICE =
    "$GOOGLE_APP_PACKAGE/com.google.android.voiceinteraction.GsaVoiceInteractionService"
internal const val CIRCLE_REPAIR_MAX_ATTEMPTS = 5
internal const val CIRCLE_REPAIR_RETRY_DELAY_MS = 250L

private const val WIRE_ACCEPTED = "accepted"
private const val WIRE_REPAIRED_ACCEPTED = "repaired_accepted"
private const val WIRE_GOOGLE_MISSING = "google_missing"
private const val WIRE_REJECTED_PREFIX = "rejected:"

/**
 * Снимок настроек ассистента из `Settings.Secure` для проверки готовности Circle to Search.
 *
 * @property assistant значение ключа `assistant`.
 * @property voiceInteractionService значение ключа `voice_interaction_service`.
 * @property assistStructureEnabled значение ключа `assist_structure_enabled` (`null` — не задано, по умолчанию включено).
 * @property assistScreenshotEnabled значение ключа `assist_screenshot_enabled` (`null` — не задано, по умолчанию включено).
 */
internal data class AssistantSettingsState(
    val assistant: String?,
    val voiceInteractionService: String?,
    val assistStructureEnabled: String?,
    val assistScreenshotEnabled: String?,
)

/** Результат попытки запуска Circle to Search с возможной авто-настройкой ассистента. */
internal sealed interface CircleToSearchOutcome {
    data object Accepted : CircleToSearchOutcome
    data object RepairedAndAccepted : CircleToSearchOutcome
    data object GoogleAssistantMissing : CircleToSearchOutcome
    data class Rejected(val currentAssistant: String?, val repaired: Boolean) : CircleToSearchOutcome
}

/** Кодирует исход Circle to Search в компактную строку для передачи через AIDL. */
internal fun CircleToSearchOutcome.encodeWire(): String = when (this) {
    CircleToSearchOutcome.Accepted -> WIRE_ACCEPTED
    CircleToSearchOutcome.RepairedAndAccepted -> WIRE_REPAIRED_ACCEPTED
    CircleToSearchOutcome.GoogleAssistantMissing -> WIRE_GOOGLE_MISSING
    is CircleToSearchOutcome.Rejected -> {
        val repairedFlag = if (repaired) "1" else "0"
        val assistant = currentAssistant.orEmpty()
        "$WIRE_REJECTED_PREFIX$repairedFlag:$assistant"
    }
}

/** Восстанавливает исход Circle to Search из AIDL-строки, безопасно сводя неизвестные значения к отказу. */
internal fun decodeCircleToSearchOutcome(wire: String?): CircleToSearchOutcome = when {
    wire == WIRE_ACCEPTED -> CircleToSearchOutcome.Accepted
    wire == WIRE_REPAIRED_ACCEPTED -> CircleToSearchOutcome.RepairedAndAccepted
    wire == WIRE_GOOGLE_MISSING -> CircleToSearchOutcome.GoogleAssistantMissing
    wire != null && wire.startsWith(WIRE_REJECTED_PREFIX) -> {
        val payload = wire.removePrefix(WIRE_REJECTED_PREFIX)
        val sep = payload.indexOf(':')
        if (sep < 0) {
            CircleToSearchOutcome.Rejected(currentAssistant = null, repaired = false)
        } else {
            val repaired = payload.substring(0, sep) == "1"
            val assistant = payload.substring(sep + 1).trim().takeIf(String::isNotEmpty)
            CircleToSearchOutcome.Rejected(currentAssistant = assistant, repaired = repaired)
        }
    }
    else -> CircleToSearchOutcome.Rejected(currentAssistant = null, repaired = false)
}

/**
 * Выбирает компонент `VoiceInteractionService` приложения Google из списка кандидатов `pkg/class`.
 *
 * Предпочитает стандартный [PREFERRED_GOOGLE_VOICE_SERVICE] и разворачивает сокращённое имя класса `pkg/.Class`.
 */
internal fun selectGoogleVoiceInteractionComponent(flattenedCandidates: List<String>): String? {
    val normalized = flattenedCandidates.mapNotNull(::normalizeGoogleComponent)
    if (normalized.isEmpty()) return null
    return normalized.firstOrNull { it == PREFERRED_GOOGLE_VOICE_SERVICE } ?: normalized.first()
}

/**
 * Выполняет запрос Circle to Search: при готовых настройках Google сразу зовёт сессию,
 * иначе (или после отказа на быстром пути) настраивает ассистента Google и повторяет вызов с паузами.
 */
internal fun runCircleToSearchWithAutoFix(
    readState: () -> AssistantSettingsState,
    resolveGoogleComponent: () -> String?,
    applyFix: (String) -> Unit,
    showSession: () -> Boolean,
    sleepMs: (Long) -> Unit,
    maxRetryAttempts: Int = CIRCLE_REPAIR_MAX_ATTEMPTS,
    retryDelayMs: Long = CIRCLE_REPAIR_RETRY_DELAY_MS,
): CircleToSearchOutcome {
    require(maxRetryAttempts > 0) { "maxRetryAttempts must be positive" }
    val initial = readState()
    if (isGoogleAssistantReady(initial) && showSession()) {
        return CircleToSearchOutcome.Accepted
    }

    val component = resolveGoogleComponent() ?: return CircleToSearchOutcome.GoogleAssistantMissing
    applyFix(component)

    repeat(maxRetryAttempts) {
        sleepMs(retryDelayMs)
        if (showSession()) {
            return CircleToSearchOutcome.RepairedAndAccepted
        }
    }

    val freshAssistant = readState().assistant?.trim()?.takeIf(String::isNotEmpty)
    return CircleToSearchOutcome.Rejected(currentAssistant = freshAssistant, repaired = true)
}

private fun isGoogleAssistantReady(state: AssistantSettingsState): Boolean =
    isGoogleComponent(state.assistant) &&
        isGoogleComponent(state.voiceInteractionService) &&
        state.assistStructureEnabled?.trim() != "0" &&
        state.assistScreenshotEnabled?.trim() != "0"

private fun isGoogleComponent(component: String?): Boolean {
    val trimmed = component?.trim() ?: return false
    val prefix = "$GOOGLE_APP_PACKAGE/"
    return trimmed.startsWith(prefix) && trimmed.length > prefix.length
}

private fun normalizeGoogleComponent(candidate: String): String? {
    val trimmed = candidate.trim()
    val prefix = "$GOOGLE_APP_PACKAGE/"
    if (!trimmed.startsWith(prefix)) return null
    val classPart = trimmed.removePrefix(prefix).trim()
    if (classPart.isEmpty()) return null
    val fullClass = if (classPart.startsWith(".")) "$GOOGLE_APP_PACKAGE$classPart" else classPart
    return "$prefix$fullClass"
}

/** Извлекает ключи ассистента из вывода `settings list --user <id> secure`. */
internal fun parseSecureSettingsList(output: String): AssistantSettingsState {
    var assistant: String? = null
    var voiceInteractionService: String? = null
    var assistStructureEnabled: String? = null
    var assistScreenshotEnabled: String? = null

    for (line in output.lineSequence()) {
        val sep = line.indexOf('=')
        if (sep <= 0) continue
        val key = line.substring(0, sep).trim()
        val value = normalizeSettingsGetOutput(line.substring(sep + 1))
        when (key) {
            "assistant" -> assistant = value
            "voice_interaction_service" -> voiceInteractionService = value
            "assist_structure_enabled" -> assistStructureEnabled = value
            "assist_screenshot_enabled" -> assistScreenshotEnabled = value
        }
    }
    return AssistantSettingsState(
        assistant = assistant,
        voiceInteractionService = voiceInteractionService,
        assistStructureEnabled = assistStructureEnabled,
        assistScreenshotEnabled = assistScreenshotEnabled,
    )
}

/** Нормализует вывод `settings get`: пустые строки и буквальное `"null"` превращает в `null`. */
internal fun normalizeSettingsGetOutput(output: String?): String? {
    val trimmed = output?.trim() ?: return null
    return if (trimmed.isEmpty() || trimmed == "null") null else trimmed
}
