# Автоматическая настройка ассистента Google для Circle to Search

## Цель

Устранить основную причину неработающего Circle to Search на китайских прошивках Vivo (OriginOS CN) без ручных кнопок настройки: при запуске `special:circle_to_search` DuoPress сам проверяет системного ассистента через уже подключённый Shizuku `UserService`, при необходимости прописывает `VoiceInteractionService` приложения Google и запускает сессию в этом же нажатии.

## Подходы

1. **Авто-починка ассистента перед вызовом + подстраховка при `false` (выбран).**
   - Если в `Settings.Secure` уже стоит Google и включён захват структуры/скриншота, работает мгновенный путь без задержек.
   - Если стоит Jovi/BlueLM, пусто или отключён захват экрана — чиним сразу до вызова `showSessionFromSession()` и делаем короткий retry, пока система перепривязывает сервис.
   - При отказе (`false`) на быстром пути делаем одну попытку пересинхронизации роли/настроек и retry.
   - Минимальные изменения: без `HiddenApiBypass`, без нового `ContentProvider`, без правки манифеста и без новых разрешений.
2. **Проверять и чинить только после `false` от `showSessionFromSession()` (отклонён).**
   - На OriginOS CN, где по умолчанию активен Jovi/BlueLM, первый вызов может вернуть `true` и открыть китайский ассистент вместо Circle to Search — авто-починка никогда не сработает.
3. **Авто-починка + автоматический fallback на «скриншот → Google Lens» (отложен на следующий шаг).**
   - Покрывает прошивки, где заблокирован сам `VoiceInteractionService`, но требует `ShotProvider` в манифесте, `screencap` и отдельного жизненного цикла окна в `MenuActivity`. Сначала делаем и проверяем Вариант 1.

## Поведение и ограничения

- **Контекст выполнения:** вся логика проверки и починки работает внутри `ShortcutUserService` под `uid = 2000` (`com.android.shell`), без `HiddenApiBypass`, без новых разрешений и без изменений `AndroidManifest.xml`.
- **Обнаружение сервиса Google:** поиск включённого сервиса `android.service.voice.VoiceInteractionService` в пакете `com.google.android.googlequicksearchbox` через `PackageManager.queryIntentServices(..., 0)`. Если сервисов несколько — предпочтение `com.google.android.voiceinteraction.GsaVoiceInteractionService`, иначе первый найденный. Если Google не установлен или сервис отключён — системные настройки не меняются, возвращается статус об отсутствии Google-ассистента.
- **Условие быстрого пути:**
  - `Settings.Secure.assistant` и `Settings.Secure.voice_interaction_service` указывают на компонент внутри пакета `com.google.android.googlequicksearchbox/` (формат `pkg/class`);
  - `assist_structure_enabled` не равен `"0"` и `assist_screenshot_enabled` не равен `"0"`.
- **Починка ассистента (внутри `Binder.clearCallingIdentity()`):**
  1. Best-effort назначение системной роли на Android 10+: `cmd role add-role-holder --user <userId> android.app.role.ASSISTANT com.google.android.googlequicksearchbox` (таймаут ~1 с, ошибка не прерывает починку).
  2. Запись в `Settings.Secure` через `shellContext.contentResolver`:
     - `assistant = <component>`
     - `voice_interaction_service = <component>`
     - `assist_structure_enabled = 1`
     - `assist_screenshot_enabled = 1`
     *(При отказе `ContentResolver` — fallback на `settings put secure` через shell в том же процессе `uid = 2000`.)*
- **Ожидание перепривязки:** после починки выполняем до 5 попыток `showSessionFromSession()` с паузой 250 мс (~1 с суммарно), завершая сразу при первом `true`.
- **Версия `UserService`:** поднимаем `UserServiceArgs.version` в `ShortcutServiceClient` (`2` → `3`), чтобы после обновления приложения Shizuku не переиспользовал старый процесс `ShortcutUserService`.
- **Диагностика (журнал):** расширяем результат `requestCircleToSearch` (без поломки существующего UX), чтобы в журнал `ActionRunner` записывалось:
  - запрос принят сразу;
  - ассистент настроен на Google и запрос принят;
  - не найден Google / сервис ассистента Google;
  - ассистент не открыл сессию (с указанием текущего значения `Settings.Secure.assistant`, чтобы по скриншоту «Диагностики» с CN Vivo было видно реальное состояние).
- **Побочный эффект (принято):** при запуске Circle to Search системный ассистент автоматически переключается на Google, если ранее был выбран другой.

## Проверка

- **Юнит-тесты:** чистый координатор логики Circle to Search (быстрый путь без починки; авто-починка до вызова при Jovi/пустом/выключенном `assist_structure_enabled`/`assist_screenshot_enabled`; починка после `false` на быстром пути; отсутствие сервиса Google без изменения настроек; выбор `GsaVoiceInteractionService` среди нескольких кандидатов; retry до успеха на N-й попытке и до исчерпания попыток).
- **Сборка и тесты:** `./gradlew testDebugUnitTest assembleDebug assembleRelease`.
- **Ручная проверка на глобальном устройстве:** выставить в системе ассистента «Нет» (или другой ассистент), нажать кнопку питания дважды с назначенным Circle to Search → DuoPress сам переключает ассистента на Google и открывает оверлей Circle to Search в том же нажатии; в «Диагностике» отражён статус с авто-настройкой.
