# Assistant Notification History Release Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Promote the physically verified shade-assistant notification-history handler to a documented, non-experimental feature in the next release PR.

**Architecture:** Keep the existing disabled-by-default Activity and user-controlled switch. Change localized user guidance and README, then prove both debug and minified release builds and open a PR against `main`.

**Tech Stack:** Existing Android/Kotlin app, AndroidX instrumentation, Gradle.

**Spec:** `docs/superpowers/specs/2026-12-04-assistant-notification-history-release-design.md`

## Global Constraints

- Leave power double-press routing and system default assignments unchanged.
- No version bump, GitHub Release publication or release APK install; PR only.
- Do not touch pre-existing untracked files.
- Run GitNexus impact before modifying a symbol and detect-changes before committing.

## Review Focus

- Locales RU and EN must both explain manual choice without the "experimental" wording.
- Missing/blocked Settings target still fails gracefully (covered by existing instrumentation tests).
- Component must stay off by default and not affect wallet intents (covered by contract test).
- Minified release must include exported handler despite R8 (verify merged manifest and release build).
- Physical tap proof comes from the previous V2515 session log, not merely intent resolution.

---

### Task 1: Promote copy and docs

**Files:**
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-en/strings.xml`
- Modify: `app/src/main/AndroidManifest.xml` (remove "experimental" comment)
- Modify: `README.md`
- Test: `app/src/androidTest/kotlin/com/krayapp/duopress/actions/AssistantHistoryHelpTest.kt`

**Interfaces:** Preserve existing `actions_assistant_history_hint` resource ID and `AssistantHistoryActivity` registration.

- [ ] **Step 1: Extend UI test first** to check localized instruction text in RU and EN: no experimental label, includes instruction to choose DuoPress if Android offers a choice. Expected RED on current copy.
- [ ] **Step 2: Update copy and documentation**, keeping manual selection honest; do not change enabled defaults or routing.
- [ ] **Step 3: Run `:app:testDebugUnitTest :app:assembleDebugAndroidTest`, and targeted instrumentation on V2515.** Expected PASS.
- [ ] **Step 4: Run GitNexus detect-changes; review staged diff; commit only Task 1 files.**

### Task 2: Release qualification and PR

**Files:** No product changes unless a test exposes a specific bug.

**Interfaces:** Consumes Task 1 copy and prior feature branch commits.

- [ ] **Step 1: Verify `:app:assembleRelease :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest`;** expected success.
- [ ] **Step 2: Run the entire debug instrumentation suite only on V2515;** expected zero failures. Confirm release merged manifest contains disabled-by-default exported `AssistantHistoryActivity` and correct action.
- [ ] **Step 3: Complete earlier device check, recording the V2515 tap trace and turning off the debug switch if feasible; report any device-state limitation.**
- [ ] **Step 4: Review whole branch, resolve important findings, check clean staged changes, push feature branch and create PR targeting `main`;** expected PR URL.
