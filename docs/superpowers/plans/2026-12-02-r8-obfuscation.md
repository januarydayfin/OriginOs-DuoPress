# R8 Release Obfuscation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Включить обфускацию release-сборки для прохождения порога Google Play 25% без нарушения работы основного жеста и Shizuku-ярлыков.

**Architecture:** Изменения ограничиваются конфигурацией Android release-сборки: R8 обфусцирует и оптимизирует код, а стандартное сжатие удаляет неиспользуемые ресурсы. Единственное заранее известное исключение — класс и Context-конструктор `ShortcutUserService`, создаваемый Shizuku по имени компонента; остальные keep-правила добавляются только по подтверждённой ошибке.

**Tech Stack:** Android Gradle Plugin 8.10.1, Gradle Groovy DSL, R8/ProGuard rules, Kotlin 2.2.21, Compose, Navigation 2.8.9, kotlinx.serialization, Shizuku 13.1.5.

**Spec:** `docs/superpowers/specs/2026-12-02-r8-obfuscation-design.md`

## Global Constraints

- Минификация включается только для `release`; поведение `debug` не меняется.
- Используются `proguard-android-optimize.txt` и `app/proguard-rules.pro`.
- Нельзя добавлять глобальный keep для `com.krayapp.duopress.**`.
- Не добавлять обфускацию ресурсов, шифрование строк или сторонние обфускаторы.
- Не включать в коммит существующие посторонние untracked-файлы, содержимое `app/release/` и файлы из `app/build/`.
- Точный процент Google Play не считается доказанным до повторной проверки нового APK/AAB.

## Review Focus

- **Shizuku создаёт `ShortcutUserService` по `ComponentName`:** класс и `public <init>(android.content.Context)` должны сохраниться; это проверяется в Task 1, Steps 5 и 7.
- **OriginOS запускает exported Activity по имени из manifest:** обфускация не должна сломать двойное нажатие; это проверяется в Task 1, Step 7.
- **Type-safe Navigation использует `@Serializable`-маршруты:** все экраны и восстановление после пересоздания процесса должны работать; это проверяется в Task 1, Step 7.
- **Сжатие ресурсов может удалить ресурс при неочевидном доступе:** темы, иконки и локализацию нужно проверить в установленном release; это проверяется в Task 1, Step 7.
- **Обфусцированные падения нечитаемы без mapping:** release должен создавать `mapping.txt`, а инструкция — требовать его архивирования; это проверяется в Task 1, Steps 5 и 6.

---

### Task 1: Release R8 и контроль совместимости

**Files:**
- Modify: `app/build.gradle:54-58`
- Create: `app/proguard-rules.pro`
- Modify: `README.md:54-65`
- Test: build output `app/build/outputs/mapping/release/mapping.txt`

**Interfaces:**
- Consumes: существующий `release` build type и `com.krayapp.duopress.platform.ShortcutUserService(android.content.Context)`.
- Produces: обфусцированный `app-release.apk`, `mapping.txt`; исходное имя и Context-конструктор `ShortcutUserService` остаются доступными Shizuku.

- [ ] **Step 1: Зафиксировать исходное состояние release**

Run: `bash gradlew :app:clean :app:assembleRelease`
Expected: `BUILD SUCCESSFUL`; release собирается без минификации.

- [ ] **Step 2: Запустить проверку обфускации и убедиться, что она падает**

Run:

```bash
python3 - <<'PY'
from pathlib import Path
mapping = Path('app/build/outputs/mapping/release/mapping.txt')
text = mapping.read_text()
assert 'com.krayapp.duopress.platform.ShortcutUserService -> com.krayapp.duopress.platform.ShortcutUserService:' in text
line = next(line for line in text.splitlines() if line.startswith('com.krayapp.duopress.ActionRunner -> '))
original, target = line[:-1].split(' -> ')
assert target != original, line
PY
```

Expected: FAIL с `FileNotFoundError`, потому что при `minifyEnabled false` mapping-файл отсутствует.

- [ ] **Step 3: Включить R8 и добавить минимальное keep-правило**

В `app/build.gradle` для `release` установить `minifyEnabled true`, `shrinkResources true` и подключить `getDefaultProguardFile('proguard-android-optimize.txt')` вместе с `'proguard-rules.pro'`.

В `app/proguard-rules.pro` добавить комментарий о reflective-запуске Shizuku и единственное правило:

```proguard
-keep class com.krayapp.duopress.platform.ShortcutUserService {
    public <init>(android.content.Context);
}
```

Не добавлять keep-правила для Activity, Navigation или serialization заранее: Android Gradle Plugin и библиотеки предоставляют стандартные правила.

- [ ] **Step 4: Собрать release и прогнать автоматические проверки**

Run: `bash gradlew :app:clean :app:assembleRelease :app:testReleaseUnitTest :app:lintRelease`
Expected: `BUILD SUCCESSFUL`, тесты и lint без новых ошибок; при R8-ошибке сохранять только конкретный класс/член, указанный диагностикой, а не весь пакет.

- [ ] **Step 5: Доказать обфускацию и сохранение Shizuku-компонента**

Повторить команду из Step 2.
Expected: PASS; mapping существует, `ActionRunner` переименован, а `ShortcutUserService` сохранил исходное имя. Дополнительно убедиться, что APK существует по пути `app/build/outputs/apk/release/app-release.apk`.

- [ ] **Step 6: Задокументировать mapping для публикации**

В разделе «Сборка и тесты» `README.md` указать, что release с R8 создаёт `app/build/outputs/mapping/release/mapping.txt`; файл нужно сохранять для каждой публикуемой версии и использовать для деобфускации стектрейсов, но не коммитить каталог `app/build/`.

- [ ] **Step 7: Проверить установленный release при наличии устройства**

Установить `app-release.apk` и проверить запуск, светлую/тёмную темы, русский/английский интерфейс, переходы по всем маршрутам, возврат назад и восстановление после пересоздания процесса. На совместимом vivo/iQOO проверить двойное нажатие и меню; при настроенном Shizuku — список, иконку и запуск ярлыка. Если устройства или Shizuku нет, записать эти сценарии как непроверенные, не заявляя ручное тестирование выполненным.

- [ ] **Step 8: Проверить область diff и закоммитить изменения**

Run `gitnexus_detect_changes` и убедиться, что рабочий код и execution flows не изменились. Затем:

```bash
git add app/build.gradle app/proguard-rules.pro README.md docs/superpowers/specs/2026-12-02-r8-obfuscation-design.md docs/superpowers/plans/2026-12-02-r8-obfuscation.md
git commit -m "build: enable release obfuscation"
```

Expected: в коммите только перечисленные файлы; `mapping.txt`, APK и посторонние untracked-файлы не добавлены.
