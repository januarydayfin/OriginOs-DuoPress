# AI Next Up Action Picker Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Заменить свич истории отдельным сценарием AI Next Up с выбором приложения, ярлыка, меню, истории уведомлений или штатного поведения кнопки в шторке.

**Architecture:** AI Next Up получает собственные настройку, ViewModel и три navigation-маршрута, но использует существующие Compose-плитки, каталог приложений, экран ярлыков и `ActionRunner`. Небольшой `AssistantActionSelection` единообразно сохраняет действие и переключает прежний manifest-компонент; основной сценарий двойного нажатия не меняет своего назначения.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, Navigation Compose, StateFlow/coroutines, SharedPreferences, JUnit4 и Compose UI tests.

**Spec:** `docs/superpowers/specs/2026-12-05-ai-next-up-action-picker-design.md`

## Global Constraints

- Без новых зависимостей и изменения `minSdk 25`; версия приложения не меняется.
- Новая установка фактически использует **AI Next Up**: компонент остаётся выключенным. При отсутствии ключа резервное сохранённое действие — `special:notification_history`, чтобы не менять поведение уже включённых установок.
- Сохранить имя `AssistantHistoryActivity`, intent-filter кнопки ассистента, настройки двойного нажатия/блокировки/меню и системный выбор обработчика пользователем.
- Добавить RU/EN-строки; под тулбаром явно указать, что настраивается кнопка AI Next Up в шторке уведомлений.
- До правки каждого существующего символа выполнить GitNexus impact и сообщить риск; перед каждым коммитом выполнить `gitnexus_detect_changes`.
- Release APK можно собрать для проверки, но нельзя публиковать или устанавливать без отдельного запроса.

## Review Focus

- Обновление с включённым старым обработчиком и отсутствующим новым ключом должно открывать историю, а новая установка — AI Next Up: `assistantActionDefaultsToHistoryWithoutWritingPreference`, `assistantDefaultsToAiNextUpAndExplainsShadeButton`.
- Ошибка включения/выключения не должна показывать ложный выбор или закрывать экран: `assistantEnableFailureKeepsPickerOpen`, `assistantDisableFailureKeepsPickerOpen`, `assistantShortcutEnableFailureDoesNotComplete`.
- Устаревший выбор приложения после смены запроса и ярлыка после потери Shizuku не должен менять назначение: `assistantRejectsStaleAppSelection`, `assistantShortcutRequiresCurrentAccess`.
- Пересоздание Activity и повторный тап не должны потерять родительский экран или завершить выбор дважды: `assistantAppPickerRestoresSearchAndParent`, `assistantAppSelectionReturnsToActionsOnce`.
- Плитка AI Next Up не должна стирать последнее действие, а повторный выбор должен включить именно его: `aiNextUpDisablesWithoutClearingSavedAction`, `savedAssistantActionCanBeSelectedAgain`.

---

### Task 1: Отдельная настройка и общий запуск истории

**Files:**
- Modify: `app/src/main/kotlin/com/krayapp/duopress/PrefsHelper.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/data/SettingsSnapshot.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/data/SharedPrefsSettingsRepository.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/ActionRunner.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/AssistantHistoryActivity.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionLabelResolver.kt`
- Modify: `app/src/test/kotlin/com/krayapp/duopress/picker/ActionPickerViewModelTest.kt` и другие test fixtures только для нового поля/ветки `SettingsChange`.
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/data/SettingsCompatibilityTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/platform/AssistantHistoryContractTest.kt`
- Docs: утверждённые design и этот plan.

**Interfaces:**
- Produces: `PrefsHelper.SPECIAL_NOTIFICATION_HISTORY = "special:notification_history"`, `DEFAULT_ASSISTANT_ACTION = SPECIAL_NOTIFICATION_HISTORY`, `getAssistantAction(Context): String`, `setAssistantAction(Context, String?)`; `SettingsSnapshot.assistantActionId: String` с default `DEFAULT_ASSISTANT_ACTION` в конце конструктора; `SettingsChange.AssistantAction(id: String)`.
- Produces: `ActionRunner` выполняет новый special ID через `openNotificationHistory`; `AssistantHistoryActivity` запускает сохранённый `assistantActionId` через `ActionRunner.runAction` и завершается.

- [ ] **Step 1: Write failing compatibility tests.** В `SettingsCompatibilityTest` добавить `assistantActionDefaultsToHistoryWithoutWritingPreference`: отсутствующий `assistant_action` даёт `special:notification_history`, не создаёт ключ и не меняет `targetId`. Добавить round-trip `SettingsChange.AssistantAction("special:menu")`, проверку trimmed-значения и fallback для `null`. Добавить `notificationHistorySpecialActionUsesExistingLauncherContract`: внутренний `ActionRunner.runSpecial` с injected `openHistory` возвращает существующие success/failure-строки и пишет target `special:notification_history` в журнал.
- [ ] **Step 2: Verify red.** Запустить `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.krayapp.duopress.data.SettingsCompatibilityTest`. Ожидаются unresolved references для новых API до реализации; без устройства зафиксировать блокировку и продолжить с compile-check после реализации.
- [ ] **Step 3: Implement persistence and execution.** Добавить `assistant_action` с legacy trim и fallback без записи на чтении; прокинуть поле через repository и label resolver. Вынести `runSpecial` в `internal` с необязательным `openHistory: () -> Boolean = { openNotificationHistory(context) }`. Перевести Activity на `ComponentActivity` + `lifecycleScope.launch`, сохранив manifest-имя и отсутствие вибрации/локскрин-логики. Обновить только необходимые test fixtures.
- [ ] **Step 4: Verify green and compatibility.** Запустить `./gradlew testDebugUnitTest assembleDebugAndroidTest`, затем connected-тесты `SettingsCompatibilityTest`, `NotificationHistoryLauncherTest`, `AssistantHistoryContractTest`. Ожидается `BUILD SUCCESSFUL`; контракт по-прежнему подтверждает disabled-by-default и независимость wallet routes.
- [ ] **Step 5: Commit the vertical backend slice.** После `gitnexus_detect_changes` и `git diff --check` добавить design, plan и файлы задачи; коммит `feat: add assistant action persistence and execution` без атрибуции ассистента.

### Task 2: Модель выбора AI Next Up

**Files:**
- Create: `app/src/main/kotlin/com/krayapp/duopress/assistant/AssistantActionSelection.kt`
- Create: `app/src/main/kotlin/com/krayapp/duopress/assistant/AssistantActionViewModel.kt`
- Create: `app/src/test/kotlin/com/krayapp/duopress/assistant/AssistantActionViewModelTest.kt`
- Create: `app/src/test/kotlin/com/krayapp/duopress/platform/FakeAssistantHistoryControl.kt`
- Modify: `app/src/test/kotlin/com/krayapp/duopress/picker/ActionPickerViewModelTest.kt` (общий `PickerSettings` принимает `AssistantAction`).

**Interfaces:**
- Consumes: `SettingsChange.AssistantAction`, `AssistantHistoryControl`, `AppCatalog`, `PickerSelection`, `AppEntry.matchesPickerQuery`.
- Produces: `AssistantActionSelection(repository, handler)` с `isEnabled(): Boolean`, `select(id: String): Boolean` (сохраняет, затем возвращает фактическое enabled), `disable(): Boolean` (возвращает `!handler.setEnabled(false)`).
- Produces: `AssistantActionViewModel(repository, catalog, selection, dispatcher = Dispatchers.IO, savedStateHandle = SavedStateHandle())`, `state: StateFlow<AssistantActionState>`, `onIntent`, `icon`, `claimSelectionCompletion`. Intents: `PickPreset(Menu|NotificationHistory)`, `UseAiNextUp`, `Search`, `PickApp(packageName, query)`, `ChangeManualPackage`, `PickManualPackage`, `ReloadApps`, `Exit`.

- [ ] **Step 1: Write failing ViewModel tests.** Покрыть `menuSelectionPersistsAndEnablesBeforeCompletion`, `historySelectionDoesNotChangePrimaryTarget`, `aiNextUpDisablesWithoutClearingSavedAction`, `savedAssistantActionCanBeSelectedAgain`, `assistantEnableFailureKeepsPickerOpen`, `assistantDisableFailureKeepsPickerOpen`, `assistantRejectsStaleAppSelection`, ручной ввод с trim, SavedStateHandle для query/manual и однократный `claimSelectionCompletion`.
- [ ] **Step 2: Verify red.** `./gradlew testDebugUnitTest --tests com.krayapp.duopress.assistant.AssistantActionViewModelTest` должен завершиться unresolved references.
- [ ] **Step 3: Implement selection coordinator.** Не очищать `assistantActionId` в `disable`; при неудачном `select` оставить сохранённый ID и вернуть `false`. Исключения repository/control пробрасывать ViewModel для состояния `Failed`, cancellation не поглощать.
- [ ] **Step 4: Implement app/manual/preset state.** Использовать `AppScope.Installed`, проверки актуального query как в основном пикере, блокировку повторного Saving/Complete и разрешение retry из Failed. Хранить `handlerEnabled: Boolean?`; выбор preset/app разрешён только для заявленных типов, двойное нажатие не записывается.
- [ ] **Step 5: Verify green and main-picker regression.** Запустить новый тест и `ActionPickerViewModelTest`; ожидается `BUILD SUCCESSFUL`, записи основного пикера остаются только `SettingsChange.Target`.
- [ ] **Step 6: Commit.** После `gitnexus_detect_changes` и `git diff --check` коммит `feat: add AI Next Up selection state`.

### Task 3: Карточка и экран выбора с пояснением

**Files:**
- Create: `app/src/main/kotlin/com/krayapp/duopress/assistant/AssistantActionScreen.kt`
- Create: `app/src/main/kotlin/com/krayapp/duopress/assistant/AssistantAppPickerScreen.kt`
- Create: `app/src/androidTest/kotlin/com/krayapp/duopress/assistant/AssistantActionScreenTest.kt`
- Create: `app/src/androidTest/kotlin/com/krayapp/duopress/assistant/AssistantActionHelpTest.kt`
- Delete: `app/src/androidTest/kotlin/com/krayapp/duopress/actions/AssistantHistoryHelpTest.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionsScreen.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionsViewModel.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/picker/ActionPickerScreen.kt` (`PickerTileRow` становится `internal`).
- Modify: `app/src/main/kotlin/com/krayapp/duopress/ui/navigation/AppRoute.kt`
- Modify: RU/EN `strings.xml`.
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/actions/ActionsScreenTest.kt`
- Test: `app/src/test/kotlin/com/krayapp/duopress/actions/ActionsViewModelTest.kt`

**Interfaces:**
- Consumes: Task 2 state/intents; `ActionTile`, `ShortcutActionTile`, `AppSearchList`, picker messages/fields.
- Produces: `AppRoute.AssistantActionPicker`; `AssistantActionScreen` и `AssistantAppPickerScreen` для подключения в Task 4. Для standalone Compose-тестов `AssistantActionContent(state, onIntent, onOpenApps, onOpenShortcuts, shizukuInstalled, onOpenShizukuStore, modifier)` виден как `internal`.
- `ActionsState` содержит `assistantEnabled: Boolean?` и `assistantActionLabel: String?`; toggle-intent/busy/failure удаляются, чтение фактического состояния при resume остаётся.

- [ ] **Step 1: Write failing Compose tests.** `assistantPickerExplainsShadeAndShowsOnlySupportedTiles`: видны пояснение, Applications, Shortcuts, Action menu, Notification history, AI Next Up; отсутствуют Torch/Camera/VPN/Circle to Search и Switch. При `handlerEnabled=false` выбран AI Next Up, при `true` — сохранённое действие. Проверить emitted intents, ручной ввод и 48dp touch targets.
- [ ] **Step 2: Replace the old switch test.** `assistantCardShowsSystemDefaultAndOpensPicker` проверяет Role.Button, подзаголовок AI Next Up и `onOpen(AssistantActionPicker)`; при enabled=true подзаголовок — Notification history. Порядок карточек: Double press, Lock screen, AI Next Up, Action menu. В `ActionsViewModelTest` заменить toggle-тесты проверками внешнего enabled и resolved label без записи настроек. Локальный help-test проверяет «шторке уведомлений» / «notification shade» в RU/EN.
- [ ] **Step 3: Verify red.** Запустить `./gradlew testDebugUnitTest --tests com.krayapp.duopress.actions.ActionsViewModelTest` и connected `ActionsScreenTest`; новые route/UI/строки отсутствуют.
- [ ] **Step 4: Implement screens and resources.** Первым item показать точное RU-пояснение из spec bodyMedium/onSurfaceVariant. Плитки: Apps+Shortcuts, Menu+History (`ic_action_log`), одиночная AI Next Up (`ic_action_assistant`); сохранить manual package, ошибки и selected/openPicker semantics. App picker использует общий `AppSearchList` и состояние родителя.
- [ ] **Step 5: Replace Actions switch with a card.** Использовать `ic_action_assistant`; enabled=true показывает resolved action, false — AI Next Up, null — без подзаголовка. Удалить toggle-код и generation из ViewModel; при repository updates вычислять `assistantActionLabel`, при probe — фактический enabled, не выдавая null за выключенное состояние.
- [ ] **Step 6: Verify green.** Запустить unit-тесты Actions/Assistant и connected `ActionsScreenTest`, `AssistantActionScreenTest`, `AssistantActionHelpTest`; затем `assembleDebugAndroidTest` для проверки остальных fixtures.
- [ ] **Step 7: Commit.** После detect-changes коммит `feat: add AI Next Up picker UI`.

### Task 4: Навигация, DI и выбор ярлыка

**Files:**
- Modify: `app/src/main/kotlin/com/krayapp/duopress/ui/navigation/AppRoute.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/ui/navigation/AppNavHost.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/MainActivity.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/AppDependencies.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/picker/ShortcutPickerViewModel.kt`
- Test: `app/src/test/kotlin/com/krayapp/duopress/picker/ShortcutPickerViewModelTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/ComposeAppIntegrationTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/ui/navigation/AppNavHostTest.kt`

**Interfaces:**
- Produces: `AppRoute.AssistantAppPicker`, `AssistantShortcutPicker`; `ShortcutPickTarget.AssistantAction`.
- `ShortcutPickerViewModel(..., target = MainAction, assistantSelection: AssistantActionSelection? = null)` для AssistantAction сохраняет `settings.assistantActionId` через coordinator, не трогая `targetId`/menu. AppDependencies предоставляет отдельный `assistantShortcutModels` и принимает optional `AssistantHistoryControl` для integration-fake.
- `AppNavigator.assistantActionPickerEntry()`; существующее завершение выбора узнаёт оба parent-route и возвращает к `Actions`, закрывая parent/child ViewModels однократно.

- [ ] **Step 1: Write failing shortcut tests.** `assistantShortcutUsesOwnSettingAndEnablesHandler`, `assistantShortcutDoesNotChangePrimaryOrMenu`, `assistantShortcutRequiresCurrentAccess`, `assistantShortcutEnableFailureDoesNotComplete`. Использовать реальный coordinator с fake control и проверить canonical `shortcut:` ID.
- [ ] **Step 2: Write failing end-to-end tests.** Добавить `assistantDefaultsToAiNextUpAndExplainsShadeButton`, `assistantHistorySelectionEnablesHandlerAndReturns`, `assistantAiNextUpDisablesWithoutClearingAction`, `assistantAppPickerRestoresSearchAndParent`, `assistantAppSelectionReturnsToActionsOnce`. Сохранять/восстанавливать `assistant_action` и состояние fake handler в `@Before/@After`.
- [ ] **Step 3: Verify red.** Запустить `ShortcutPickerViewModelTest` и указанные integration-тесты; ожидаются отсутствующие target/routes и отсутствие вложенной навигации.
- [ ] **Step 4: Implement AssistantAction shortcut target.** Проверять Shizuku до записи; success — `Complete`, ошибка handler — `Failed`, потеря доступа — прежний `refreshAccess`. Добавить фабрики DI и один общий platform control для Actions, AssistantActionViewModel и shortcut picker.
- [ ] **Step 5: Wire the three-screen flow.** Зарегистрировать titles AI Next Up/Apps/Shortcuts, resume-safe открытие дочерних маршрутов, Back во время Saving/Complete и `Exit` для всех новых ViewModels. `CompleteSelection` использовать повторно; расширить только распознавание parent в `completeActionSelection`. Добавить новые routes в `AppNavHostTest` и slide/back checks.
- [ ] **Step 6: Verify green and regressions.** Запустить все unit-тесты picker/assistant/actions, `assembleDebugAndroidTest`, затем connected `ComposeAppIntegrationTest`, `AppNavHostTest` и Assistant UI tests. Ожидается `BUILD SUCCESSFUL`; основной double-press tests должны пройти без изменения ожиданий.
- [ ] **Step 7: Commit.** После detect-changes и diff review коммит `feat: wire AI Next Up apps and shortcuts`.

### Task 5: Документация и полная проверка

**Files:**
- Modify: `README.md`
- Modify: `app/src/main/AndroidManifest.xml` (только актуализировать комментарий обработчика).

**Interfaces:**
- Consumes: полный сценарий Tasks 1–4.
- Produces: RU/EN-инструкция выбора AI Next Up без описания старого свича.

- [ ] **Step 1: Update user documentation.** Описать плитку AI Next Up, пять вариантов выбора, пояснение про шторку, default для новой установки и сохранение истории у текущих включённых пользователей. Не обещать автоматическое системное назначение и не менять версию.
- [ ] **Step 2: Run static and JVM verification.** `./gradlew testDebugUnitTest lintDebug` и `git diff --check`; ожидается `BUILD SUCCESSFUL`, нет удалённых unrelated настроек или untracked пользовательских `.claude/`, `AGENTS.md`, `CLAUDE.md` в diff.
- [ ] **Step 3: Run device and release verification.** `./gradlew connectedDebugAndroidTest assembleRelease`; записать число тестов/результат устройства и успех R8. Не устанавливать и не публиковать release APK. Физическую кнопку AI Next Up отдельно отметить проверенной только при реальном тапе.
- [ ] **Step 4: Review final impact and commit documentation.** Выполнить `gitnexus_detect_changes`, сверить changed symbols/processes только с AI Next Up и обоснованными общими добавлениями; коммит `docs: document AI Next Up action picker` либо исправления отдельными conventional commits.
