# Vivo Power Button Tutorial Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавить полноэкранный RU/EN-туториал включения двойного нажатия кнопки питания на Global и Chinese-прошивках vivo, открываемый из нового `TopAppBar` экрана «Действия».

**Architecture:** `AppNavHost` владеет тулбаром Actions и принимает слот его действий; `MainActivity` владеет видимостью туториала и передаёт platform-callbacks. Новый `PowerButtonTutorialSheet` локально хранит выбранный таб и два независимых `PagerState`, а небольшие функции platform-слоя создают intents и выполняют fallback в Google.

**Tech Stack:** Kotlin, Jetpack Compose Foundation/Material 3 1.3.2, Navigation Compose, Android Intent/PackageManager, JUnit4 и Compose UI tests.

**Spec:** `docs/superpowers/specs/2026-12-05-vivo-power-button-tutorial-design.md`

## Global Constraints

- Без новых зависимостей, изменения `minSdk 25`, версии приложения и сохранённых настроек.
- Использовать Material 3 1.3.2: `rememberModalBottomSheetState(skipPartiallyExpanded = true)`; не переносить более новый `rememberBottomSheetState` из актуальной онлайн-документации.
- Добавить все новые строки в `values/strings.xml` и `values-en/strings.xml`; табы переключаются только нажатием, страницы — свайпом.
- Скопировать шесть исходных JPG без кадрирования в `drawable-nodpi`; изображения показывать через `ContentScale.Fit`.
- UI не вызывает `startActivity` напрямую. До правки каждого существующего символа выполнить GitNexus impact и сообщить риск; перед каждым коммитом — `gitnexus_detect_changes` и `git diff --check`.
- Не трогать существующие untracked `.claude/`, `.superpowers/`, `AGENTS.md`, `CLAUDE.md`, `app/release/`; не публиковать и не устанавливать APK без отдельной просьбы.

## Review Focus

- Отсутствующий или незапускающийся `com.vivo.wallet` должен вести в Google по `vivo 钱包 apk download`: `missingVivoWalletFallsBackToGoogleSearch`, `failedVivoWalletLaunchFallsBackToGoogleSearch` в Task 1.
- Отсутствие обработчика настроек или браузера не должно падать: `failedSearchReturnsFalse` и проверка safe-start в Task 1.
- Малая высота и крупный шрифт не должны вызывать вертикальную прокрутку, обрезать скриншот или прятать индикаторы: `pageContentFitsWithoutVerticalScrollingAtLargeFont` в Task 4.
- Повторное открытие должно начинаться с Global/1, а переключение табов внутри одного показа — помнить страницы: `pagerPositionsSurviveTabChanges` в Task 2 и `reopenedTutorialStartsFromGlobalFirstPage` в Task 3.
- Кнопки помощи/закрытия/действий должны быть доступны TalkBack и иметь touch target не менее 48dp: semantics/assertions в Tasks 2–3; touch targets табов дополнительно проверяются в Task 5.
- В светлой и тёмной Material You теме капсула таббара должна давать контрастные selected/unselected-состояния без иконок: `tabsUseReverieCapsuleStyle` в Task 5 проверяет точные цвета на контрольной схеме и центрирование label.
- `TopAppBar` не должен образовывать полосу другого цвета, а текст страницы — прижиматься к таббару: `topBarUsesBottomSheetContainerColor` и `tabBarHasEightDpSpacingBeforePageContent` в Task 6.

---

### Task 1: Intents настроек, vivo 钱包 и Google-fallback

**Files:**
- Create: `app/src/main/kotlin/com/krayapp/duopress/platform/TutorialLauncher.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/platform/PlatformRequestHost.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/platform/TutorialLauncherTest.kt`
- Docs: `docs/superpowers/plans/2026-12-05-vivo-power-button-tutorial.md`

**Interfaces:**
- Produces: `internal const val VIVO_WALLET_PACKAGE = "com.vivo.wallet"`, `internal fun tutorialSettingsIntent(): Intent`.
- Produces: `internal fun openVivoWalletOrSearch(walletLaunchIntent: () -> Intent?, start: (Intent) -> Boolean): Boolean`.
- Produces в `PlatformRequestHost`: `fun openTutorialSettings(): Boolean` и `fun openVivoWalletTutorial(): Boolean` для Task 3.

- [ ] **Step 1: Write failing launcher tests.** Добавить `settingsIntentUsesAndroidSettingsAction`; проверить `Settings.ACTION_SETTINGS`. Добавить тесты: установленный wallet запускается одним intent без поиска; `null` или `false` при запуске wallet ведёт к одному `ACTION_VIEW` с `https://www.google.com/search?q=vivo%20%E9%92%B1%E5%8C%85%20apk%20download`; успешный wallet не открывает поиск; неудачный поиск возвращает `false`.
- [ ] **Step 2: Verify red.** Запустить `bash gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.krayapp.duopress.platform.TutorialLauncherTest`; до реализации ожидаются unresolved references. Без устройства зафиксировать это и использовать `bash gradlew :app:assembleDebugAndroidTest` для red compile-check.
- [ ] **Step 3: Implement launcher functions.** `openVivoWalletOrSearch` сначала пробует переданный launch intent, затем создаёт web-intent с точным URL. В `PlatformRequestHost` получать wallet intent через `activity.packageManager.getLaunchIntentForPackage(VIVO_WALLET_PACKAGE)` внутри `platformOrNull`, запускать оба сценария через существующий safe `start`.
- [ ] **Step 4: Verify green.** Повторить targeted connected-test; также запустить `NotificationHistoryLauncherTest` и `ShizukuInstallTest`. Ожидается `BUILD SUCCESSFUL`, прежние launcher-контракты не изменены.
- [ ] **Step 5: Commit.** После impact/detect-changes и diff-check закоммитить launcher, host, тест и этот plan: `feat: add tutorial external launchers`.

### Task 2: Полноэкранный туториал, ресурсы и Compose-тесты

**Files:**
- Create: `app/src/main/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheet.kt`
- Create: `app/src/main/res/drawable-nodpi/tutorial_global_1.jpg`, `tutorial_global_2.jpg`, `tutorial_global_3.jpg`, `tutorial_chinese_1.jpg`, `tutorial_chinese_2.jpg`, `tutorial_chinese_3.jpg`
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheetTest.kt`

**Interfaces:**
- Produces: `@Composable fun PowerButtonTutorialSheet(onDismiss: () -> Unit, onOpenSettings: () -> Unit, onOpenVivoWallet: () -> Unit, modifier: Modifier = Modifier)`.
- Использует `R.drawable.tutorial_*`; test tags: `tutorial_sheet`, `tutorial_pager`, `tutorial_page_indicator_<global|chinese>_<0..2>`.
- Потребляет callbacks Task 1 только через wiring Task 3, без Android Context в composable.

- [ ] **Step 1: Write failing sheet tests.** Проверить первоначальный Global/1; клики по `tutorial_open_settings` и `tutorial_open_vivo_wallet` передают ровно один callback; закрытие вызывает `onDismiss`. Добавить `pagerPositionsSurviveTabChanges`: Global/2 остаётся Global/2 после перехода на Chinese и обратно. Пролистать оба региона до страниц 2 и 3, проверяя тексты и `assertIsSelected()` соответствующих точек; свайп страницы не меняет таб.
- [ ] **Step 2: Add accessibility and compact-layout tests.** Close и обе action-кнопки имеют click action и высоту не менее 48dp. Компактное поведение без вертикальной прокрутки проверяется отдельно в Task 4; здесь убедиться, что индикаторы остаются доступны при `fontScale = 2f` и высоте viewport 480dp.
- [ ] **Step 3: Verify red.** Запустить `bash gradlew :app:assembleDebugAndroidTest` и targeted `PowerButtonTutorialSheetTest` при наличии устройства; ожидаются отсутствующие composable и ресурсы.
- [ ] **Step 4: Add exact localized content.** Добавить `tutorial_title`, `tutorial_tab_global`, `tutorial_tab_chinese`, `tutorial_step`, `tutorial_open_settings`, `tutorial_open_vivo_wallet`, шесть `tutorial_<region>_step_<n>`. RU: «Глобальный»/«Китайский», EN: «Global»/«Chinese»; формулировки — дословно по разделу «Содержимое» spec. Использовать существующий `btn_close` для close.
- [ ] **Step 5: Implement the sheet.** В Material 3 1.3.2 использовать `ModalBottomSheet`, `rememberModalBottomSheetState(skipPartiallyExpanded = true)`, полноразмерный modifier и `sheetMaxWidth = Dp.Unspecified`. Добавить заголовок с close, `PrimaryTabRow`, два `rememberPagerState { 3 }` и отображение только выбранного региона через `when`, без pager для табов. Под каждым `HorizontalPager` показать три точки с localized `tutorial_step` и selected-semantics.
- [ ] **Step 6: Implement reusable page content.** Страница — Column без вертикальной прокрутки: текст, опциональная Button, Image. Пейджер занимает оставшуюся высоту, индикаторы закреплены под ним; Image использует оставшуюся высоту страницы и `ContentScale.Fit`, декоративный `contentDescription = null`. Скопировать исходники из `~/Downloads/Global/{1,2,3}.jpg` и `~/Downloads/Chinese/{1,2,3}.jpg` в соответствующие resource names.
- [ ] **Step 7: Verify green and commit.** Запустить targeted sheet tests и `bash gradlew :app:assembleDebug :app:lintDebug`; после detect-changes/diff-check коммит `feat: add vivo power button tutorial sheet`.

### Task 3: TopAppBar Actions и сквозное подключение

**Files:**
- Create: `app/src/main/res/drawable/ic_action_help.xml`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/ui/navigation/AppNavHost.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionsScreen.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/MainActivity.kt`
- Modify: RU/EN `strings.xml` только для `tutorial_open`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/ui/navigation/AppNavHostTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/ComposeAppIntegrationTest.kt`

**Interfaces:**
- Consumes: `PowerButtonTutorialSheet` из Task 2; `PlatformRequestHost.openTutorialSettings/openVivoWalletTutorial` из Task 1.
- Produces: необязательный параметр `AppNavHost(actionsToolbarActions: @Composable () -> Unit = {})`, выводимый только для `AppRoute.Actions`; существующие `menuEditorActions` и nested routes не меняют контракт.
- `MainActivity` использует `rememberSaveable` для видимости шита; при новом показе создаёт sheet заново, поэтому его внутреннее состояние сбрасывается.

- [ ] **Step 1: Write failing navigation/integration tests.** В `AppNavHostTest` добавить `actionsToolbarSlotAppearsOnlyOnActionsRoot`: help присутствует на Actions и исчезает на Settings/Diagnostics/nested route. В `ComposeAppIntegrationTest` добавить открытие по content description `tutorial_open`, закрытие через `btn_close`, сохранение существующего `heading(R.string.nav_actions)` и `reopenedTutorialStartsFromGlobalFirstPage`.
- [ ] **Step 2: Verify red.** Запустить targeted `AppNavHostTest` и `ComposeAppIntegrationTest`; до реализации отсутствуют slot и `tutorial_open`.
- [ ] **Step 3: Move Actions title into TopAppBar.** В `AppNavHost` для Actions показать `TopAppBar` с `nav_actions`, heading-semantics, существующими safeDrawing horizontal+top insets и `actionsToolbarActions`; nested top bar оставить прежним. Удалить только встроенный заголовок из `ActionsScreen`, сохранив карточки, прокрутку и KDoc актуальными.
- [ ] **Step 4: Wire help and sheet in MainActivity.** Добавить vector «? в круге» и локализованный `tutorial_open`. В слоте Actions использовать `IconButton`/`Icon` с content description и стандартным размером touch target. При `showPowerButtonTutorial` вызвать `PowerButtonTutorialSheet`, передав `host::openTutorialSettings`, `host::openVivoWalletTutorial` и закрытие state; видимость хранить в `rememberSaveable`.
- [ ] **Step 5: Verify targeted green and regressions.** Запустить `ActionsScreenTest`, `AppNavHostTest`, `PowerButtonTutorialSheetTest`, `TutorialLauncherTest`, `ComposeAppIntegrationTest`. Проверить, что help отсутствует вне Actions, заголовок не дублируется в body, external buttons остаются в sheet после возврата из внешнего приложения.
- [ ] **Step 6: Run full verification.** Выполнить `bash gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug :app:assembleRelease` и `git diff --check`. Затем `bash gradlew :app:connectedDebugAndroidTest` на доступном тестовом устройстве/эмуляторе; отдельно записать недоступные device-проверки. На устройстве вручную проверить RU/EN, светлую/тёмную тему, крупный шрифт, полноэкранную высоту, читаемость шести скриншотов и возврат из Settings/vivo 钱包/Google.
- [ ] **Step 7: Final review and commit.** Выполнить `gitnexus_detect_changes`, сверить diff только с туториалом/Actions toolbar, обновить актуальный KDoc и закоммитить `feat: open vivo tutorial from actions toolbar`. Не добавлять атрибуцию ассистента.

### Task 4: Страница пейджера без вертикальной прокрутки

**Files:**
- Modify: `app/src/main/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheet.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheetTest.kt`
- Docs: `docs/superpowers/specs/2026-12-05-vivo-power-button-tutorial-design.md`, `docs/superpowers/plans/2026-12-05-vivo-power-button-tutorial.md`

**Interfaces:**
- Consumes: существующие `PowerButtonTutorialContent`, `TutorialPage` и test tags `tutorial_pager`, `tutorial_page_<region>_<index>`, `tutorial_image_<region>_<index>`.
- Produces: прежний публичный контракт туториала; меняется только внутренняя раскладка страницы.

- [ ] **Step 1: Replace the scrolling regression test.** Заменить `pageContentScrollsWhilePagerIndicatorsRemainVisible` на `pageContentFitsWithoutVerticalScrollingAtLargeFont`: при viewport 480dp и `fontScale = 2f` текст, action-кнопка, изображение и индикаторы должны быть видимы без `performScrollTo`; границы изображения должны оставаться внутри пейджера, а вертикальный свайп не должен менять положение содержимого.
- [ ] **Step 2: Replace the full-width image expectation.** Переименовать `tutorialImagesFillAvailablePageWidth` в проверку того, что изображение занимает доступную область под текстом/кнопкой и не выходит за пределы пейджера. Удалить pixel-assertions обязательного заполнения боковых краёв: `ContentScale.Fit` теперь допускает пустые области по бокам.
- [ ] **Step 3: Verify red.** Собрать debug и androidTest APK, установить их на CPH2487 и запустить `PowerButtonTutorialSheetTest` через `am instrument`. Ожидается FAIL новых проверок на текущей ширине скриншота и наличии вертикальной прокрутки.
- [ ] **Step 4: Implement fit-within-remaining-height layout.** В `TutorialPage` удалить `verticalScroll`/`rememberScrollState`; текст и опциональная кнопка оставить с естественной высотой, изображению дать оставшуюся высоту через существующий Compose `weight`, сохранив `fillMaxWidth`, `ContentScale.Fit`, `contentDescription = null` и test tag. Убрать ставшие ненужными sizing-обёртки и imports, не меняя остальные экраны.
- [ ] **Step 5: Verify targeted green.** Повторить `PowerButtonTutorialSheetTest`: ожидаются 10/10 PASS, включая крупный шрифт, доступные touch targets, свайпы и независимые позиции пейджеров.
- [ ] **Step 6: Run full verification and review.** Выполнить JVM unit tests, lint, debug/release builds и полный AndroidJUnitRunner на CPH2487. Перед коммитом выполнить `gitnexus_detect_changes` и `git diff --check`, провести независимое ревью diff и проверить актуальность KDoc.
- [ ] **Step 7: Commit, update PR and install.** Закоммитить `fix: fit tutorial pages without vertical scrolling`, отправить ветку в существующий PR #18, установить актуальный debug APK на CPH2487 и запустить `MainActivity`. Не добавлять атрибуцию ассистента.

### Task 5: Капсульный таббар в стиле Reverie

**Files:**
- Modify: `app/src/main/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheet.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheetTest.kt`
- Docs: `docs/superpowers/specs/2026-12-05-vivo-power-button-tutorial-design.md`, `docs/superpowers/plans/2026-12-05-vivo-power-button-tutorial.md`

**Interfaces:**
- Consumes: существующие `TutorialRegion`, `selectedRegion`, Material 3 `PrimaryTabRow` и готовый блок Reverie `MainScreen.kt:146-203`.
- Produces: прежние tab labels, click/selected semantics и независимые пейджеры; новые test tags не требуются — тесты используют text/click semantics и пиксели фона.

- [ ] **Step 1: Write the failing visual regression test.** Добавить `tabsUseReverieCapsuleStyle`: на контрольной `lightColorScheme` измерить фон внутри selected tab как `primary`, unselected как `surfaceContainer`, проверить те же цвета после смены таба и центрирование текста по горизонтали без иконки. В `actionAndCloseButtonsHaveAccessibleTouchTargets` добавить высоту обоих табов не менее 48dp и сохранить `assertIsSelected`.
- [ ] **Step 2: Verify red.** Собрать debug/androidTest APK и запустить `PowerButtonTutorialSheetTest#tabsUseReverieCapsuleStyle` на CPH2487. Ожидается FAIL: исходный `PrimaryTabRow` не даёт selected-заливку `primary` в центре таба.
- [ ] **Step 3: Copy the Reverie capsule implementation.** Перенести блок `WalpSchedule/.../MainScreen.kt:146-203`: `PrimaryTabRow` с horizontal padding 12dp, `RoundedCornerShape(999.dp)`, `surfaceContainer`, пустым divider и indicator `tabIndicatorOffset(...).fillMaxSize().padding(4.dp).background(primary, RoundedCornerShape(999.dp))`. Скопировать Row с `zIndex(1f)`, vertical padding 20dp, `fillMaxSize`, `combinedClickable`, центрированием и `LocalRippleConfiguration provides null`; удалить Icon/Space/long-click. Нажатие заменить на `selectedRegion = region`, текст оставить `labelLarge` с `onPrimary`/`primary`; добавить только `semantics(mergeDescendants = true) { selected = ... }`, не переписывая блок на стандартные `Tab`.
- [ ] **Step 4: Verify targeted green.** Повторить весь `PowerButtonTutorialSheetTest`: ожидаются 11/11 PASS, включая отсутствие вертикальной прокрутки, переключение табов нажатием и сохранение позиций пейджеров.
- [ ] **Step 5: Run full verification and review.** Выполнить JVM unit tests, lint, debug/release builds и полный AndroidJUnitRunner на CPH2487 без действий на устройстве во время прогона. Перед коммитом выполнить `gitnexus_detect_changes`, `git diff --check`, независимое ревью и KDoc-проверку.
- [ ] **Step 6: Commit, update PR and install.** Закоммитить `feat: restyle tutorial tabs as Reverie capsule`, отправить ветку в PR #18, обновить описание, установить debug APK на CPH2487 и вручную сверить Global/Chinese с Reverie. Не добавлять атрибуцию ассистента.

### Task 6: Фон TopAppBar и отступ после таббара

**Files:**
- Modify: `app/src/main/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheet.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/tutorial/PowerButtonTutorialSheetTest.kt`
- Docs: `docs/superpowers/specs/2026-12-05-vivo-power-button-tutorial-design.md`, `docs/superpowers/plans/2026-12-05-vivo-power-button-tutorial.md`

**Interfaces:**
- Consumes: существующие `PowerButtonTutorialContent`, `TopAppBar`, капсульный `PrimaryTabRow` и `BottomSheetDefaults.ContainerColor` из Material 3 1.3.2.
- Produces: прежние публичные контракты; изменяются только цвет контейнера TopAppBar и вертикальная раскладка между таббаром и пейджером.

- [ ] **Step 1: Write failing visual regression tests.** Добавить `topBarUsesBottomSheetContainerColor`: на контрольной схеме с разными `surface`/`surfaceContainerLow` измерить свободный от текста пиксель TopAppBar и сравнить с фактическим `BottomSheetDefaults.ContainerColor`. Добавить `tabBarHasEightDpSpacingBeforePageContent`: сравнить `step.top - selectedTab.bottom` с 8dp на unclipped DP-границах.
- [ ] **Step 2: Verify red.** Собрать debug/androidTest APK и запустить оба новых теста на CPH2487. Ожидаются FAIL: TopAppBar использует `surface`, а расстояние между таббаром и текстом равно 0dp.
- [ ] **Step 3: Implement the two visual fixes.** В `TopAppBar` передать `TopAppBarDefaults.topAppBarColors(containerColor = BottomSheetDefaults.ContainerColor)`. Сразу после капсульного `PrimaryTabRow` добавить `Spacer(Modifier.height(8.dp))`, соответствующий `Space(sSize)` в Reverie; скопированный таббар не менять. Удалить устаревший нижний `Spacer` страницы, который после отказа от прокрутки вместе с интервалом отнимал 24dp и при новом отступе сжимал изображение до нуля при 480dp/fontScale=2.
- [ ] **Step 4: Verify targeted green.** Повторить весь `PowerButtonTutorialSheetTest`: ожидаются 13/13 PASS, включая капсулу, отсутствие вертикальной прокрутки и прежние accessibility-проверки.
- [ ] **Step 5: Run full verification and review.** Выполнить JVM unit tests, lint, debug/release builds и полный AndroidJUnitRunner на CPH2487 без действий на устройстве во время прогона. Перед коммитом выполнить `gitnexus_detect_changes`, `git diff --check`, независимое ревью и KDoc-проверку.
- [ ] **Step 6: Commit, update PR and install.** Закоммитить `fix: align tutorial top bar and tab spacing`, отправить ветку в PR #18, обновить описание, установить debug APK на CPH2487 и вручную проверить однородный фон и отступ. Не добавлять атрибуцию ассистента.
