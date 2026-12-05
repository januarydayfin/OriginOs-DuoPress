package com.krayapp.duopress

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.krayapp.duopress.actions.ActionsViewModel
import com.krayapp.duopress.actions.LegacyActionLabelResolver
import com.krayapp.duopress.assistant.AssistantActionSelection
import com.krayapp.duopress.assistant.AssistantActionViewModel
import com.krayapp.duopress.data.SharedPrefsSettingsRepository
import com.krayapp.duopress.diagnostics.DiagnosticsViewModel
import com.krayapp.duopress.menu.MenuEditorViewModel
import com.krayapp.duopress.picker.ActionPickerViewModel
import com.krayapp.duopress.picker.ShortcutPickerViewModel
import com.krayapp.duopress.picker.ShortcutPickTarget
import com.krayapp.duopress.platform.AndroidAppCatalog
import com.krayapp.duopress.platform.AndroidAssistantHistoryControl
import com.krayapp.duopress.platform.AndroidDeviceStatusProbe
import com.krayapp.duopress.platform.AndroidHandlerProbe
import com.krayapp.duopress.platform.AndroidShortcutControl
import com.krayapp.duopress.platform.AndroidShortcutGateway
import com.krayapp.duopress.platform.AssistantHistoryControl
import com.krayapp.duopress.platform.HandlerProbe
import com.krayapp.duopress.platform.ShortcutControl
import com.krayapp.duopress.platform.ShortcutGateway
import com.krayapp.duopress.platform.isShizukuInstalled
import com.krayapp.duopress.platform.isSupportedVendor
import com.krayapp.duopress.platform.shizukuAccessChanges
import com.krayapp.duopress.platform.shizukuInstallChecks
import com.krayapp.duopress.settings.SettingsViewModel
import kotlinx.coroutines.flow.Flow

/** Один набор зависимостей launcher, без ссылки на окно или Activity. */
internal class AppDependencies(
    context: Context,
    shortcuts: ShortcutGateway? = null,
    shortcutControl: ShortcutControl? = null,
    handlerProbe: HandlerProbe = AndroidHandlerProbe(context.applicationContext),
    assistantHistoryControl: AssistantHistoryControl = AndroidAssistantHistoryControl(context.applicationContext),
    private val isSupportedDevice: () -> Boolean = {
        isSupportedVendor(Build.MANUFACTURER, Build.BRAND)
    },
    shizukuInstalled: (suspend () -> Boolean)? = null,
    shizukuPackageChecks: Flow<Unit>? = null,
) {
    private val appContext = context.applicationContext
    private val repository = SharedPrefsSettingsRepository(appContext)
    private val device = AndroidDeviceStatusProbe(appContext)
    private val catalog = AndroidAppCatalog(appContext)
    private val labels = LegacyActionLabelResolver(appContext)
    private val assistantSelection = AssistantActionSelection(repository, assistantHistoryControl)
    private val androidShortcuts by lazy { AndroidShortcutGateway(appContext) }
    private val shortcutGateway by lazy { shortcuts ?: androidShortcuts }
    val shortcutControl = shortcutControl ?: AndroidShortcutControl { androidShortcuts }
    val shizukuInstalled: suspend () -> Boolean = shizukuInstalled ?: { isShizukuInstalled(appContext) }
    val shizukuPackageChecks: Flow<Unit> = shizukuPackageChecks ?: shizukuInstallChecks(appContext)
    val shizukuAccess: Flow<Boolean> = shizukuAccessChanges(status = { shortcutGateway.status() })

    fun shouldWarnAboutVendor(): Boolean = !isSupportedDevice() &&
        !PrefsHelper.preferences(appContext).getBoolean(SKIP_VENDOR_WARNING, false)

    fun skipVendorWarning() {
        PrefsHelper.preferences(appContext).edit { putBoolean(SKIP_VENDOR_WARNING, true) }
    }

    /**
     * Проверяет, разрешён ли показ стартового диалога маршрутов в новом запуске.
     *
     * @return `false`, если пользователь ранее выбрал «Не показывать снова».
     */
    fun shouldShowHandlerSetupDialog(): Boolean =
        !PrefsHelper.preferences(appContext).getBoolean(SKIP_HANDLER_SETUP_DIALOG, false)

    /** Сохраняет постоянный отказ от стартового диалога маршрутов. */
    fun skipHandlerSetupDialog() {
        PrefsHelper.preferences(appContext).edit { putBoolean(SKIP_HANDLER_SETUP_DIALOG, true) }
    }

    val menuShortcutModels = viewModelFactory {
        initializer {
            ShortcutPickerViewModel(repository, catalog, shortcutGateway, createSavedStateHandle(),
                target = ShortcutPickTarget.MenuItem)
        }
    }

    val assistantShortcutModels = viewModelFactory {
        initializer {
            ShortcutPickerViewModel(
                repository,
                catalog,
                shortcutGateway,
                createSavedStateHandle(),
                target = ShortcutPickTarget.AssistantAction,
                assistantSelection = assistantSelection,
            )
        }
    }

    val routeModels = viewModelFactory {
        initializer { ActionsViewModel(repository, handlerProbe, labels, assistantHistoryControl = assistantHistoryControl) }
        initializer { AssistantActionViewModel(repository, catalog, assistantSelection, savedStateHandle = createSavedStateHandle()) }
        initializer { SettingsViewModel(repository, device) }
        initializer { DiagnosticsViewModel(repository, handlerProbe, appContext.packageName) }
        initializer { ActionPickerViewModel(repository, catalog, savedStateHandle = createSavedStateHandle()) }
        initializer { ShortcutPickerViewModel(repository, catalog, shortcutGateway, createSavedStateHandle()) }
        initializer { MenuEditorViewModel(repository, catalog, savedState = createSavedStateHandle()) }
    }

    private companion object {
        const val SKIP_VENDOR_WARNING = "skip_unsupported_vendor_warning"
        const val SKIP_HANDLER_SETUP_DIALOG = "skip_handler_setup_dialog"
    }
}
