# Assistant Notification History Test Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A reversible switch on DuoPress's «Действия» screen makes it a candidate for the vivo notification-shade assistant button and opens the phone's system notification history when that button reaches DuoPress.

**Architecture:** Add a separate, disabled-by-default Activity for the assistant action; enable it with `PackageManager`, independently of the two wallet routes. The Actions ViewModel reads the component's real enabled state through a small platform interface; the Activity launches Settings and records the outcome in the existing diagnostics log.

**Tech Stack:** Existing Kotlin Android app, Jetpack Compose, Android `PackageManager`, AndroidX instrumentation/JUnit.

**Spec:** `docs/superpowers/specs/2026-12-04-assistant-notification-history-test-design.md`

## Global Constraints

- Experimental route only: `vivo.intent.action.assistant.suggestionspace`; leave both `NFC_*` routes and double-press settings unchanged.
- Initial state: off; off removes DuoPress as a candidate, not merely suppresses the action.
- History action on V2515: `android.settings.NOTIFICATION_HISTORY` → `com.android.settings/.notification.history.NotificationHistoryActivity`; no documented public constant was found, so treat this as vendor/device-specific and fail gracefully elsewhere.
- Never silently assign DuoPress as the system default or claim the physical button is handled just because the component is enabled.
- Do not overwrite pre-existing untracked files in the repository. Before editing each existing symbol run GitNexus upstream impact and report risk; before each commit run `gitnexus_detect_changes`.

## Review Focus

- A vendor Settings build without a history handler: record an error, never crash (Task 1).
- Settings rejects the launch: record an error, never crash (Task 1).
- App restarts or OS changes the component state externally: switch reflects `PackageManager`, not a cached preference (Task 2).
- Component disabled after having been enabled: assistant filter disappears, existing wallet routes stay resolvable (Task 1).
- Vivo dispatches an explicit intent: do not report interception from resolver tests alone; verify actual tap and report uncertainty honestly (Task 3).

---

### Task 1: Reversible handler and notification history launch

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/kotlin/com/krayapp/duopress/AssistantHistoryActivity.kt`
- Create: `app/src/main/kotlin/com/krayapp/duopress/platform/AssistantHistoryControl.kt`
- Create: `app/src/main/kotlin/com/krayapp/duopress/platform/NotificationHistoryLauncher.kt`
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml` (diagnostic statuses)
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/platform/AssistantHistoryContractTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/platform/NotificationHistoryLauncherTest.kt`

**Interfaces:**
- Produces `interface AssistantHistoryControl { fun isEnabled(): Boolean; fun setEnabled(enabled: Boolean): Boolean }`.
- Produces `class AndroidAssistantHistoryControl(context: Context) : AssistantHistoryControl` targeting `AssistantHistoryActivity` and `const val ACTION_VIVO_ASSISTANT = "vivo.intent.action.assistant.suggestionspace"`. `setEnabled` returns a fresh read after toggling; throw on platform errors.
- Produces `fun openNotificationHistory(context: Context, canResolve: (Intent) -> Boolean = { it.resolveActivity(context.packageManager) != null }, start: (Intent) -> Unit = context::startActivity): Boolean`; intent action `android.settings.NOTIFICATION_HISTORY`, package `com.android.settings`, flag `FLAG_ACTIVITY_NEW_TASK`.
- Activity receives source intent, calls the launcher, logs success/failure using `PrefsHelper.saveTriggerLog(context, sourceIntent, launchedTarget, status)`, then finishes. No notification contents are accessed.

- [ ] **Step 1: Write failing instrumentation tests.** `assistantComponentIsOffByDefaultAndTogglingOnlyChangesItsOwnResolution` checks manifest default disabled, enables the assistant route, disables it and checks the wallet routes remain; always restore the original state in `finally`. `historyIntentTargetsSettingsAndStartsWhenAvailable`, `missingHistoryHandlerReturnsFalse`, `securityRejectionReturnsFalse` assert launcher output with injected lambdas, never navigating during the test.
- [ ] **Step 2: Run the targeted tests** via `bash gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.package=com.krayapp.duopress.platform`; expect FAIL until the component and launcher exist.
- [ ] **Step 3: Implement the manifest, control, launcher and thin Activity.** Register exported `AssistantHistoryActivity` with `android:enabled="false"` and a filter with `ACTION_VIVO_ASSISTANT`, `CATEGORY_DEFAULT` and the vendor's same-name category; do not attach it to `SwipeEntryActivity`. Read actual state via `getComponentEnabledSetting` with manifest default off, toggle with `setComponentEnabledSetting(..., PackageManager.DONT_KILL_APP)` and re-read. Handle absent/blocked Settings without crashing and log the result.
- [ ] **Step 4: Re-run targeted instrumentation; expect PASS**, including preservation of both existing routes.
- [ ] **Step 5: Run GitNexus detect-changes; selectively commit only Task 1 files.**

### Task 2: Main-screen test switch

**Files:**
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionsViewModel.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/actions/ActionsScreen.kt`
- Modify: `app/src/main/kotlin/com/krayapp/duopress/AppDependencies.kt`
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml`
- Test: `app/src/test/kotlin/com/krayapp/duopress/actions/ActionsViewModelTest.kt`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/actions/ActionsScreenTest.kt`

**Interfaces:**
- Append required `assistantHistoryControl: AssistantHistoryControl` to the `ActionsViewModel` constructor; supply `AndroidAssistantHistoryControl(appContext)` in `AppDependencies` and a fake in the one existing test fixture.
- Add `ActionsIntent.ToggleAssistantHistory`, `ActionsState.assistantHistoryEnabled: Boolean?` (`null` while loading), and a failure indicator; `RefreshHandler` also refreshes this status on resume.

- [ ] **Step 1: Write failing ViewModel tests** `toggleReadsActualComponentState`, `resumeRefreshesExternallyChangedState`, `toggleFailurePreservesDisplayedActualState`; use a fake `AssistantHistoryControl`.
- [ ] **Step 2: Write failing Compose test** `assistantHistorySwitchStartsOffAndEmitsToggle`, asserting `Role.Switch`, min 48 dp touch target, explanatory text (enabled is not proof of interception), checked state and emitted intent.
- [ ] **Step 3: Run `bash gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`; expect failures for the new state/intent.**
- [ ] **Step 4: Add the ViewModel wiring, Russian/English copy, and a switch row near the handler summaries in `ActionsScreen` using the existing `ListItem` + `toggleable(Role.Switch)` pattern.** Read state after every toggle/resume; on failure leave the actual state visible and show a readable error.
- [ ] **Step 5: Run unit tests and targeted instrumentation; expect PASS.**
- [ ] **Step 6: Run GitNexus detect-changes; selectively commit only Task 2 files.**

### Task 3: Integration check on V2515

**Files:** No product changes unless a test exposes a specific bug; report device results and retain/revert switch state as the user requests.

**Interfaces:** Uses the two preceding tasks, `adb` on `adb-10AG231HSR004B5-W0sakp._adb-tls-connect._tcp`.

- [ ] **Step 1: Verify** `bash gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest`; expect successful tasks.
- [ ] **Step 2: Install only the debug APK on V2515** (not the existing `com.krayapp.duopress` release); on a fresh install confirm the assistant component is disabled, otherwise record/preserve the previous debug component state; confirm `android.settings.NOTIFICATION_HISTORY` still resolves.
- [ ] **Step 3: Enable the switch in debug DuoPress and check intent resolution** via `cmd package query-activities`; ask the user to tap the real shade button. Capture logcat and diagnostics; check whether the system chooser offers DuoPress and whether history opens.
- [ ] **Step 4: Disable the switch and confirm its candidate disappears (unless the user requests it stay enabled); report actual device behavior**, including any explicit-dispatch limitation and whether the system default was manually changed.
