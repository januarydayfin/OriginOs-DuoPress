# Handler Setup Dialog Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Показывать при запуске диалог настройки маршрутов, если хотя бы один обработчик не назначен, с немедленным закрытием и сохраняемым «Не показывать снова».

**Architecture:** Общий composable блока маршрутов используется экраном «Действия» и новым диалогом; оба получают один `ActionsState` и отправляют существующие `ActionsIntent`. `LauncherContent` владеет показом в пределах запуска, а `AppDependencies` — постоянным отказом в SharedPreferences.

**Tech Stack:** Kotlin, Jetpack Compose Foundation/Material 3, Navigation Compose, существующие `PlatformRequest`/`PlatformRequestHost`, JUnit4, Kotlin coroutines test и Compose UI tests.

**Spec:** `docs/superpowers/specs/2026-12-05-handler-setup-dialog-design.md`

## Global Constraints

- Без новых зависимостей, изменения `minSdk 25`, версии приложения и существующего таймера `CLOSE_DELAY_MS = 3_000L` диалога вендора.
- Использовать существующие строки `card_handler_title`, `handler_route_*`, `handler_route_hint`, `vendor_warning_opt_out` и `btn_close`; новые RU/EN-строки не требуются.
- Новый диалог закрывается сразу по «Закрыть»; «Назад» и тап вне диалога его не закрывают. Предупреждение о вендоре имеет приоритет.
- UI не вызывает `startActivity` напрямую: настройка маршрута идёт через `ActionsIntent` и существующий `PlatformRequest`.
- До правки каждого существующего символа выполнить GitNexus impact и сообщить риск; перед каждым коммитом — `gitnexus_detect_changes` и `git diff --check`.
- Не трогать существующие untracked `.claude/`, `.superpowers/`, `AGENTS.md`, `CLAUDE.md`, `app/release/` и `docs/superpowers/plans/2026-12-05-vivo-power-button-tutorial.md`; не публиковать и не устанавливать APK без отдельной просьбы.

## Review Focus

- `Loading`, `ThisApp`, `OtherApp` и `Unavailable` не должны открывать диалог: `handlerSetupIsRequiredOnlyForNoSpecificRoute` и `assignedAndUnavailableRoutesDoNotShowDialog` в Task 2.
- Один неназначенный маршрут при назначенном втором должен открыть диалог и запустить intent именно своего маршрута: `unassignedRouteShowsDialogAndCloseIsImmediatelyAvailable` и `dialogConfigureLaunchesSelectedRouteIntent` в Task 2.
- Обычное закрытие не должно возвращаться после recreate, но должно повториться при новом запуске: `ordinaryCloseSurvivesRecreateButNotNewLaunch` в Task 2.
- Выбранный флажок должен пережить recreate, а сохранённый отказ — новый запуск: `optOutSurvivesRecreateAndNewLaunch` в Task 2.
- Стартовые диалоги не должны накладываться, а диалог маршрутов не должен исчезать по «Назад»/тапу вне: `vendorWarningIsShownBeforeHandlerSetup` и `backAndOutsideClickDoNotDismissHandlerSetup` в Task 2.

---

### Task 1: Общий блок маршрутов и presentational-диалог

**Files:**
- Create: `app/src/main/kotlin/com/krayapp/duopress/actions/HandlerSetupDialog.kt`
- Create: `app/src/main/kotlin/com/krayapp/duopress/ui/common/DoNotShowAgainRow.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionsScreen.kt:76-94`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/ui/common/VendorWarningDialog.kt:46-57`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/actions/HandlerSetupDialogTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/ui/common/DoNotShowAgainRowTest.kt`
- Docs: `docs/superpowers/specs/2026-12-05-handler-setup-dialog-design.md`, `docs/superpowers/plans/2026-12-05-handler-setup-dialog.md`

**Interfaces:**
- Produces: `@Composable internal fun HandlerRoutesContent(state: ActionsState, onIntent: (ActionsIntent) -> Unit)` в `ActionsScreen.kt`; содержит оба маршрута, подсказку и `platformLaunchFailed`.
- Produces: `@Composable internal fun DoNotShowAgainRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier)`; использует строку `vendor_warning_opt_out`.
- Produces: `@Composable internal fun HandlerSetupDialog(state: ActionsState, onIntent: (ActionsIntent) -> Unit, onClose: (doNotShowAgain: Boolean) -> Unit)` для Task 2.
- Consumes: существующие `ActionsState`, `ActionsIntent`, `HandlerSummary`, Material 3 `AlertDialog`; Android Context в composable не нужен.

- [ ] **Step 1: Write failing dialog tests.** В `HandlerSetupDialogTest` проверить заголовок `card_handler_title`, оба route-title, подсказку, ошибку запуска и сразу доступную `btn_close`. Добавить `configureButtonUsesActionsIntent`: нажатие для `SwipeRoute.Wallet` передаёт ровно `ActionsIntent.ResolveHandler(SwipeRoute.Wallet)`. Добавить `closeReturnsCheckboxStateWithoutDelay`: обычное закрытие возвращает `false`, а после нажатия на `vendor_warning_opt_out` — `true`; ожидания таймера в тесте нет.
- [ ] **Step 2: Write failing shared-row tests.** В `DoNotShowAgainRowTest` проверить `Role.Checkbox`, изменение состояния нажатием на строку и минимальную высоту 48dp. По `getUnclippedBoundsInRoot` проверить вертикальный зазор не менее 8dp от предшествующего текста и горизонтальный зазор не менее 8dp между Checkbox с test tag `do_not_show_again_checkbox` и подписью.
- [ ] **Step 3: Verify red.** Запустить `bash gradlew :app:assembleDebugAndroidTest`; ожидаются unresolved references на новые composable. При доступном устройстве дополнительно запустить targeted `HandlerSetupDialogTest` и `DoNotShowAgainRowTest` через `:app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=...` и зафиксировать FAIL.
- [ ] **Step 4: Extract reusable route content.** Вынести существующие `SwipeRoute.entries`, `handler_route_hint` и `actions_platform_launch_failed` из `ActionsScreen` в `HandlerRoutesContent` с `Column(verticalArrangement = Arrangement.spacedBy(12.dp))`; `HandlerSummary` оставить private. В `ActionsScreen` заменить только этот блок вызовом общего composable, сохранив внешний scroll, заголовок и карточки действий.
- [ ] **Step 5: Implement shared opt-out row and dialog.** В `DoNotShowAgainRow` добавить `padding(top = 8.dp)`, `heightIn(min = 48.dp)`, существующее `toggleable(..., role = Role.Checkbox)`, `Checkbox`, `Spacer(Modifier.width(8.dp))` и подпись. Использовать компонент в `VendorWarningDialog` без изменения его задержки и dismiss-правил. В `HandlerSetupDialog` использовать `AlertDialog` с `onDismissRequest = {}`, обоими `DialogProperties` равными `false`, `rememberSaveable` для флажка, вертикальным scroll текста, общими route-content и opt-out row; `TextButton` `btn_close` всегда enabled.
- [ ] **Step 6: Verify green and regressions.** Повторить targeted новые тесты, затем `ActionsScreenTest` и `VendorWarningIntegrationTest`. Ожидается `BUILD SUCCESSFUL`; без устройства выполнить `bash gradlew :app:assembleDebugAndroidTest` и явно записать недоступную device-проверку.
- [ ] **Step 7: Commit.** После `gitnexus_detect_changes` и `git diff --check` добавить только файлы Task 1 и коммит `feat: add reusable handler setup dialog`; атрибуцию ассистента не добавлять.

### Task 2: Стартовая видимость, постоянный отказ и сквозное подключение

**Files:**
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionsViewModel.kt:35-48`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/AppDependencies.kt:61-67,99-101`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/MainActivity.kt:162-214,370-375`
- Test: `app/src/test/kotlin/com/krayapp/duopress/actions/ActionsViewModelTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/HandlerSetupDialogIntegrationTest.kt` (create)
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/ComposeAppIntegrationTest.kt:80-103`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/VendorWarningIntegrationTest.kt:28-48`

**Interfaces:**
- Produces: `internal val ActionsState.needsHandlerSetup: Boolean`, равный `true` только при наличии хотя бы одного `HandlerStatus.NoSpecificHandler` среди `SwipeRoute.entries`.
- Produces в `AppDependencies`: `fun shouldShowHandlerSetupDialog(): Boolean` и `fun skipHandlerSetupDialog()`; ключ SharedPreferences `skip_handler_setup_dialog`, default `false`.
- Consumes: `HandlerSetupDialog`, `HandlerRoutesContent` и `DoNotShowAgainRow` из Task 1; существующие `PlatformRequests` остаются общими для экрана и диалога.

- [ ] **Step 1: Write failing state and integration tests.** В `ActionsViewModelTest.handlerSetupIsRequiredOnlyForNoSpecificRoute` проверить `false` для пустого/`Loading`, `ThisApp`, `OtherApp`, `Unavailable` и `true` для Wallet-only и BaseApp-only `NoSpecificHandler`. Создать `HandlerSetupDialogIntegrationTest` с fake `HandlerProbe`, сохранением/восстановлением обоих opt-out ключей и сценариями из Review Focus: смешанные маршруты; отсутствие показа для assigned/unavailable только после публикации результата пробы; обычное закрытие + recreate + новый launch; флажок + recreate + новый launch; vendor-first; back/outside при двух неназначенных маршрутах; захват неявного intent выбранного маршрута с `CATEGORY_DEFAULT` через существующий монитор instrumentation. Для configure использовать `onAllNodesWithText(actions_configure_handler).onLast()`: диалог подключается после находящегося под ним `ActionsScreen`.
- [ ] **Step 2: Isolate unrelated integration suites.** В `ComposeAppIntegrationTest` и `VendorWarningIntegrationTest` сохранять исходное значение `skip_handler_setup_dialog`, устанавливать его в `true` на время старых тестов и восстанавливать в `@After`. Новый `HandlerSetupDialogIntegrationTest` этот ключ очищает перед каждым тестом и сам проверяет production-условие.
- [ ] **Step 3: Verify red.** Запустить `bash gradlew :app:testDebugUnitTest --tests "com.krayapp.duopress.actions.ActionsViewModelTest"` и `bash gradlew :app:assembleDebugAndroidTest`; ожидаются unresolved `needsHandlerSetup` либо failing startup assertions. При доступном устройстве запустить targeted `HandlerSetupDialogIntegrationTest` и зафиксировать FAIL до wiring.
- [ ] **Step 4: Implement setup predicate and preference.** Добавить вычисляемый `needsHandlerSetup` через `SwipeRoute.entries.any { handler[it]?.status == HandlerStatus.NoSpecificHandler }`. В `AppDependencies` читать `skip_handler_setup_dialog` в `shouldShowHandlerSetupDialog` и записывать `true` через существующий `androidx.core.content.edit` в `skipHandlerSetupDialog`; существующие vendor-методы и ключ не менять.
- [ ] **Step 5: Wire startup visibility in LauncherContent.** Создать `var showHandlerSetup by rememberSaveable { mutableStateOf(session.dependencies.shouldShowHandlerSetupDialog()) }`. В ветке `AppRoute.Actions` после `ActionsScreen` вызывать `HandlerSetupDialog` только при `!warnAboutVendor && showHandlerSetup && state.needsHandlerSetup`, передавая `state` и `model::onIntent`. В `onClose` при `doNotShowAgain` вызвать `skipHandlerSetupDialog`, затем установить `showHandlerSetup = false`; vendor-dialog и `PlatformRequests` оставить на прежних местах.
- [ ] **Step 6: Verify targeted green and existing flows.** Запустить unit-тест, targeted `HandlerSetupDialogIntegrationTest`, затем `ComposeAppIntegrationTest` и `VendorWarningIntegrationTest`. Проверить, что configure из диалога проходит тот же `PlatformRequest`, возврат из системного выбора обновляет статус и не порождает повторный intent. Без устройства зафиксировать ограничение и выполнить доступные compile/unit-проверки.
- [ ] **Step 7: Run full verification.** Выполнить `bash gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug :app:assembleRelease` и `git diff --check`. На доступном устройстве выполнить `bash gradlew :app:connectedDebugAndroidTest`; отдельно записать любые недоступные device-проверки, не заявляя их успешными.
- [ ] **Step 8: Final review and commit.** Выполнить `gitnexus_detect_changes`, сверить diff только с диалогом маршрутов и изоляцией его тестов, обновить KDoc новых публичных/internal контрактов и закоммитить `feat: remind about unassigned handlers on launch`. Не добавлять атрибуцию ассистента.
