# Circle to Search Auto-Fix Assistant Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Автоматически проверять и при необходимости настраивать `VoiceInteractionService` приложения Google через Shizuku `ShortcutUserService` при запуске `special:circle_to_search`, с коротким retry и информативным логом в диагностике.

**Architecture:** Вся логика принятия решения (проверка быстрого пути, выбор компонента `VoiceInteractionService` Google, запуск починки, цикл retry и кодирование результата для AIDL) выносится в чистый Kotlin-модуль `CircleToSearchCoordinator.kt` без зависимостей от Android SDK. `ShortcutUserService` реализует платформенные примитивы под `uid = 2000` (`com.android.shell`: чтение/запись `Settings.Secure`, поиск сервиса Google через `PackageManager`, best-effort `cmd role`, вызов `showSessionFromSession`), а `ActionRunner` записывает подробный локализованный статус в журнал диагностики.

**Tech Stack:** Android/Kotlin, AIDL, Shizuku 13.1.5 (`UserService`), JUnit 4, Gradle.

**Spec:** [`docs/superpowers/specs/2026-12-12-circle-to-search-auto-fix-design.md`](../specs/2026-12-12-circle-to-search-auto-fix-design.md)

## Global Constraints

- Без `HiddenApiBypass`, без новых зависимостей, без новых разрешений и без изменений `AndroidManifest.xml`.
- Работа только через уже существующий `ShortcutUserService` под `Process.SHELL_UID` (`uid = 2000`, `com.android.shell`), с проверкой `enforceAppCaller()`, `Process.myUid() == Process.SHELL_UID`, `user == Process.myUserHandle()` и `Binder.clearCallingIdentity()`.
- Поднять `UserServiceArgs.version` в `ShortcutServiceClient` с `2` до `3`.
- Не использовать скрытый `UserHandle.getIdentifier()` — для `userId` вычислять `Process.myUid() / 100_000`.
- Перед редактированием существующих символов проверять `gitnexus_impact`; перед коммитом выполнять `gitnexus_detect_changes`.
- В коммитах не добавлять `Co-Authored-By: Claude ...`.

## Review Focus

1. **`assistant` указывает на Google, но `voice_interaction_service` пуст/чужой или `assist_structure_enabled` / `assist_screenshot_enabled` равен `"0"`:** быстрый путь не срабатывает, запускается авто-починка до первого `showSessionFromSession()` → Task 1, `repairsBeforeInvokeWhenVoiceServiceOrFlagsBroken`.
2. **На чистом глобальном устройстве `assist_structure_enabled` и `assist_screenshot_enabled` равны `null` (ключи ещё не создавались):** `null` трактуется как включённое значение по умолчанию, срабатывает быстрый путь без починки и пауз → Task 1, `fastPathAcceptsNullDefaultFlagsWithoutRepair`.
3. **На быстром пути (`assistant` и `voice_interaction_service` уже Google) `showSessionFromSession()` возвращает `false`:** выполняется одна пересинхронизация (роль + `Settings.Secure`) и retry, без повторного бесконечного ремонта → Task 1, `repairsOnceWhenFastPathReturnsFalse`.
4. **Google App не установлен или у него нет включённого `VoiceInteractionService`:** системные настройки ассистента не перезаписываются (`applyFix` не вызывается), возвращается `GoogleAssistantMissing` → Task 1, `missingGoogleServiceDoesNotMutateSettings`.
5. **Прошивка сбросила `assistant` обратно на Jovi после починки, и все 5 попыток retry вернули `false`:** в `Rejected(currentAssistant, repaired = true)` попадает свежепрочитанное значение `assistant`, а не кэшированное до починки → Task 1, `exhaustedRetriesReportFreshAssistantValue`.

---

### Task 1: Чистый координатор и протокол результата (`CircleToSearchCoordinator`)

**Files:**
- Create: `app/src/main/kotlin/com/krayapp/duopress/platform/CircleToSearchCoordinator.kt`
- Test: `app/src/test/kotlin/com/krayapp/duopress/platform/CircleToSearchCoordinatorTest.kt`

**Interfaces:**
- Consumes: none (чистый Kotlin, без Android SDK).
- Produces (в пакете `com.krayapp.duopress.platform`):
  - `internal const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"`
  - `internal const val PREFERRED_GOOGLE_VOICE_SERVICE = "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService"`
  - `internal const val CIRCLE_REPAIR_MAX_ATTEMPTS = 5`
  - `internal const val CIRCLE_REPAIR_RETRY_DELAY_MS = 250L`
  - `internal data class AssistantSettingsState(val assistant: String?, val voiceInteractionService: String?, val assistStructureEnabled: String?, val assistScreenshotEnabled: String?)`
  - `internal sealed interface CircleToSearchOutcome`: `Accepted`, `RepairedAndAccepted`, `GoogleAssistantMissing`, `Rejected(val currentAssistant: String?, val repaired: Boolean)`
  - `internal fun CircleToSearchOutcome.encodeWire(): String`
  - `internal fun decodeCircleToSearchOutcome(wire: String?): CircleToSearchOutcome`
  - `internal fun selectGoogleVoiceInteractionComponent(flattenedCandidates: List<String>): String?`
  - `internal fun runCircleToSearchWithAutoFix(readState: () -> AssistantSettingsState, resolveGoogleComponent: () -> String?, applyFix: (String) -> Unit, showSession: () -> Boolean, sleepMs: (Long) -> Unit, maxRetryAttempts: Int = CIRCLE_REPAIR_MAX_ATTEMPTS, retryDelayMs: Long = CIRCLE_REPAIR_RETRY_DELAY_MS): CircleToSearchOutcome`

- [ ] **Step 1: Write the failing unit tests**

Создать `app/src/test/kotlin/com/krayapp/duopress/platform/CircleToSearchCoordinatorTest.kt` с проверками:
- `fastPathAcceptsNullDefaultFlagsWithoutRepair`: `assistant` и `voiceInteractionService` равны `PREFERRED_GOOGLE_VOICE_SERVICE`, флаги `null`, `showSession` возвращает `true` → `Accepted`, `applyFix` не вызывался, `sleepMs` не вызывался, `showSession` вызван 1 раз.
- `repairsBeforeInvokeWhenVoiceServiceOrFlagsBroken`: три кейса — (a) `assistant = "com.vivo.agent/.Service"`, (b) `assistant` Google, `voiceInteractionService = null`, (c) оба Google, но `assistStructureEnabled = "0"` или `assistScreenshotEnabled = "0"`. Во всех случаях `applyFix` вызывается до `showSession`, `showSession` возвращает `false, false, true` → `RepairedAndAccepted`, `sleepMs` вызван 2 раза по `250L`.
- `repairsOnceWhenFastPathReturnsFalse`: состояние уже валидно для Google, но первый `showSession` возвращает `false`, затем после `applyFix` возвращает `false, true` → `RepairedAndAccepted`, `applyFix` вызван 1 раз, `sleepMs` вызван 1 раз.
- `missingGoogleServiceDoesNotMutateSettings`: `assistant = "com.vivo.agent/.Service"`, `resolveGoogleComponent` возвращает `null` → `GoogleAssistantMissing`, `applyFix` не вызывался, `showSession` не вызывался.
- `exhaustedRetriesReportFreshAssistantValue`: `assistant` сначала `"com.vivo.agent/.Jovi"`, после `applyFix` `readState` возвращает `"com.vivo.agent/.ResetByRom"`, `showSession` всегда `false` → `Rejected(currentAssistant = "com.vivo.agent/.ResetByRom", repaired = true)`, `showSession` вызван ровно `5` раз, `sleepMs` вызван `4` раза по `250L`.
- `selectGoogleVoiceInteractionComponentPrefersGsaAndNormalizes`: среди `["com.other/.Svc", "com.google.android.googlequicksearchbox/.Other", "com.google.android.googlequicksearchbox/com.google.android.voiceinteraction.GsaVoiceInteractionService"]` выбирает `PREFERRED_GOOGLE_VOICE_SERVICE`; при одном кандидате `"com.google.android.googlequicksearchbox/.CustomService"` нормализует к `"com.google.android.googlequicksearchbox/com.google.android.googlequicksearchbox.CustomService"`; при пустом/чужом списке возвращает `null`.
- `wireEncodingRoundTrip`: проверяет `encodeWire` / `decodeCircleToSearchOutcome` для `Accepted`, `RepairedAndAccepted`, `GoogleAssistantMissing`, `Rejected(null, false)`, `Rejected("com.vivo.agent/.Jovi", true)`, и неизвестной/null строки (безопасно в `Rejected(null, false)`).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests "com.krayapp.duopress.platform.CircleToSearchCoordinatorTest"`
Expected: FAIL (классы и функции не найдены).

- [ ] **Step 3: Implement `CircleToSearchCoordinator.kt`**

Реализовать в `app/src/main/kotlin/com/krayapp/duopress/platform/CircleToSearchCoordinator.kt` все функции и типы из блока **Interfaces**:
- `isGoogleAssistantReady(state)`: `assistant` и `voiceInteractionService` начинаются с `"$GOOGLE_APP_PACKAGE/"` и не пустые после `/`, `assistStructureEnabled?.trim() != "0"`, `assistScreenshotEnabled?.trim() != "0"`.
- `runCircleToSearchWithAutoFix`:
  1. Читает `initial = readState()`.
  2. Если `isGoogleAssistantReady(initial)` и `showSession()` вернул `true` → `Accepted`.
  3. Иначе вызывает `val component = resolveGoogleComponent() ?: return GoogleAssistantMissing`.
  4. Вызывает `applyFix(component)`.
  5. Цикл `attempt in 0 until maxRetryAttempts`: если `showSession()` вернул `true` → `RepairedAndAccepted`; если `attempt + 1 < maxRetryAttempts`, вызывает `sleepMs(retryDelayMs)`.
  6. Если все попытки `false` → читает `readState().assistant?.trim()?.takeIf(String::isNotEmpty)` и возвращает `Rejected(currentAssistant, repaired = true)`.
- `encodeWire()` / `decodeCircleToSearchOutcome()`: формат `"accepted"`, `"repaired_accepted"`, `"google_missing"`, `"rejected:<0|1>:<assistant>"`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew testDebugUnitTest --tests "com.krayapp.duopress.platform.CircleToSearchCoordinatorTest"`
Expected: PASS (все тесты зелёные).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/kotlin/com/krayapp/duopress/platform/CircleToSearchCoordinator.kt app/src/test/kotlin/com/krayapp/duopress/platform/CircleToSearchCoordinatorTest.kt
git commit -m "feat: add Circle to Search assistant auto-fix coordinator"
```

---

### Task 2: Платформенная интеграция в `ShortcutUserService`, AIDL, `ShortcutServiceClient` и журнал `ActionRunner`

**Files:**
- Modify: `app/src/main/aidl/com/krayapp/duopress/platform/IShortcutService.aidl`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/platform/ShortcutUserService.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/platform/ShortcutServiceClient.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/ActionRunner.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/res/values-en/strings.xml`
- Test: `app/src/test/kotlin/com/krayapp/duopress/platform/CircleToSearchCoordinatorTest.kt` (или новый `CircleToSearchStatusFormatTest.kt` при выделении форматирования)

**Interfaces:**
- Consumes: все символы из Task 1 (`CircleToSearchCoordinator.kt`).
- Produces:
  - `IShortcutService.aidl`: `String requestCircleToSearch() = 5;`
  - `ShortcutServiceClient.requestCircleToSearch(): CircleToSearchOutcome` (с `UserServiceArgs.version(3)`)
  - `ActionRunner`: запись локализованного результата для всех 4 исходов `CircleToSearchOutcome` в журнал диагностики.

- [ ] **Step 1: Обновить AIDL и строковые ресурсы**

1. В `app/src/main/aidl/com/krayapp/duopress/platform/IShortcutService.aidl` изменить метод `= 5` на `String requestCircleToSearch() = 5;`.
2. Добавить строки в `app/src/main/res/values/strings.xml` и `app/src/main/res/values-en/strings.xml`:
   - `log_circle_repaired_requested`: `Circle to Search: ассистент настроен на Google, запрос принят` / `Circle to Search: assistant set to Google, request accepted`
   - `log_circle_google_missing`: `Circle to Search: не найден сервис ассистента Google` / `Circle to Search: Google assistant service not found`
   - `log_circle_rejected_with_assistant`: `Circle to Search: ассистент не открыл сессию (%1$s)` / `Circle to Search: assistant did not open a session (%1$s)`
   - `log_circle_rejected_after_repair`: `Circle to Search: ассистент не открыл сессию после настройки (%1$s)` / `Circle to Search: assistant did not open a session after setup (%1$s)`
   - `circle_assistant_none`: `не назначен` / `none`

- [ ] **Step 2: Реализовать авто-починку в `ShortcutUserService.kt`**

В `app/src/main/kotlin/com/krayapp/duopress/platform/ShortcutUserService.kt`:
- Выделить общий `private val shellContext by lazy { ... }` (проверка `Process.myUid() == Process.SHELL_UID` и `context.createPackageContext("com.android.shell", 0)`), использовать его и в `launcherApps`, и в `requestCircleToSearch()`.
- В `override fun requestCircleToSearch(): String`:
  - сохранить проверки `enforceAppCaller()`, `Process.myUid() == Process.SHELL_UID`, `user == Process.myUserHandle()` и блок `Binder.clearCallingIdentity()` / `finally { Binder.restoreCallingIdentity(identity) }`;
  - делегировать логику в `runCircleToSearchWithAutoFix(...)` и вернуть `.encodeWire()`:
    - `readState`: чтение `"assistant"`, `"voice_interaction_service"`, `"assist_structure_enabled"`, `"assist_screenshot_enabled"` из `Settings.Secure.getString(shellContext.contentResolver, ...)`;
    - `resolveGoogleComponent`: `shellContext.packageManager.queryIntentServices(Intent("android.service.voice.VoiceInteractionService").setPackage(GOOGLE_APP_PACKAGE), 0)` → `ComponentName(it.packageName, it.name).flattenToString()` → `selectGoogleVoiceInteractionComponent(...)`;
    - `applyFix(component)`:
      1. Best-effort `cmd role add-role-holder --user <userId> android.app.role.ASSISTANT com.google.android.googlequicksearchbox` через `ProcessBuilder` с таймаутом `1_000 ms` (`userId = Process.myUid() / 100_000`); ошибки и таймаут не фатальны (`destroyForcibly()`).
      2. Запись 4 ключей (`assistant`, `voice_interaction_service`, `assist_structure_enabled = "1"`, `assist_screenshot_enabled = "1"`) через `Settings.Secure.putString(shellContext.contentResolver, key, value)`; если какой-то `putString` вернул `false` или бросил `Exception` — fallback через `ProcessBuilder("/system/bin/settings", "put", "secure", "--user", userId.toString(), key, value)` с таймаутом `1_000 ms`.
    - `showSession`: вынесенный приватный `invokeVoiceInteractionSession()` с прежней логикой `SystemServiceHelper.getSystemService("voiceinteraction")` и `showSessionFromSession` (4- и 3-аргументной перегрузки);
    - `sleepMs`: `Thread.sleep(it)`.

- [ ] **Step 3: Обновить `ShortcutServiceClient.kt` и `ActionRunner.kt`**

1. В `app/src/main/kotlin/com/krayapp/duopress/platform/ShortcutServiceClient.kt`:
   - поднять `.version(2)` → `.version(3)`;
   - изменить `suspend fun requestCircleToSearch(): CircleToSearchOutcome = withService { decodeCircleToSearchOutcome(it.requestCircleToSearch()) }`.
2. В `app/src/main/kotlin/com/krayapp/duopress/ActionRunner.kt`:
   - в `requestCircleToSearch(...)` обработать все ветки `CircleToSearchOutcome` и записать в журнал соответствующую строку из новых ресурсов (для `Rejected` подставлять `outcome.currentAssistant ?: context.getString(R.string.circle_assistant_none)`).

- [ ] **Step 4: Run unit tests and debug/release builds**

Run: `./gradlew testDebugUnitTest assembleDebug assembleRelease`
Expected: BUILD SUCCESSFUL, все unit-тесты зелёные, debug и release APK собираются без ошибок R8/AIDL.

- [ ] **Step 5: Run GitNexus change check and commit**

Выполнить `gitnexus_detect_changes(scope: "all")` (или `"staged"` после `git add`), проверить что затронуты только ожидаемые символы, и закоммитить:
```bash
git add app/src/main/aidl/com/krayapp/duopress/platform/IShortcutService.aidl \
        app/src/main/kotlin/com/krayapp/duopress/platform/ShortcutUserService.kt \
        app/src/main/kotlin/com/krayapp/duopress/platform/ShortcutServiceClient.kt \
        app/src/main/kotlin/com/krayapp/duopress/ActionRunner.kt \
        app/src/main/res/values/strings.xml \
        app/src/main/res/values-en/strings.xml
git commit -m "feat: auto-fix Google assistant before Circle to Search via Shizuku"
```
