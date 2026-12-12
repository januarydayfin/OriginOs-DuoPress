package com.krayapp.duopress.platform

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.system.exitProcess
import rikka.shizuku.SystemServiceHelper

/** Выполняет вызовы от имени ADB shell, по запросу только из DuoPress. */
@RequiresApi(Build.VERSION_CODES.R)
class ShortcutUserService(private val context: Context) : IShortcutService.Stub() {
    private val shellContext by lazy {
        check(Process.myUid() == Process.SHELL_UID) { "Shizuku must run as ADB shell" }
        try {
            context.createPackageContext("com.android.shell", 0)
        } catch (e: PackageManager.NameNotFoundException) {
            throw IllegalStateException("Android shell package is not available", e)
        }
    }

    private val launcherApps by lazy {
        checkNotNull(shellContext.getSystemService(LauncherApps::class.java))
            .also { check(it.hasShortcutHostPermission()) { "Shell has no shortcut host permission" } }
    }

    override fun listShortcuts(packageName: String): List<ShortcutInfo> {
        val user = enforceAppCaller()
        val query = LauncherApps.ShortcutQuery().setPackage(packageName).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED_BY_ANY_LAUNCHER,
        )
        return launcherApps.getShortcuts(query, user).orEmpty().filter { it.isEnabled }
    }

    override fun createLaunchIntent(packageName: String, shortcutId: String): PendingIntent? {
        val user = enforceAppCaller()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) error("Shortcut PendingIntent requires Android 12")
        return launcherApps.getShortcutIntent(packageName, shortcutId, null, user)
    }

    override fun startShortcut(packageName: String, shortcutId: String) {
        val user = enforceAppCaller()
        check(Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
        launcherApps.startShortcut(packageName, shortcutId, null, null, user)
    }

    override fun getShortcutIcon(shortcut: ShortcutInfo, densityDpi: Int, sizePx: Int): Bitmap? {
        enforceAppCaller()
        return renderShortcutIcon(launcherApps.getShortcutIconDrawable(shortcut, densityDpi), sizePx)
    }

    /**
     * Передаёт ассистенту запрос Circle to Search, при необходимости автоматически
     * настраивая VoiceInteractionService Google через shell; ответ не подтверждает появление оверлея.
     */
    override fun requestCircleToSearch(): String {
        val user = enforceAppCaller()
        check(Process.myUid() == Process.SHELL_UID) { "Shizuku must run as ADB shell" }
        check(user == Process.myUserHandle()) { "Circle to Search is unavailable in this Android user profile" }

        val identity = Binder.clearCallingIdentity()
        try {
            return runCircleToSearchWithAutoFix(
                readState = ::readAssistantSettingsState,
                resolveGoogleComponent = ::resolveGoogleVoiceInteractionComponent,
                applyFix = ::applyGoogleAssistantFix,
                showSession = ::invokeVoiceInteractionSession,
                sleepMs = { ms ->
                    try {
                        Thread.sleep(ms)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IllegalStateException("Circle to Search retry interrupted", e)
                    }
                },
            ).encodeWire()
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun readAssistantSettingsState(): AssistantSettingsState {
        val userId = (Process.myUid() / PER_USER_RANGE).toString()
        val listOutput = runShellCommandWithOutput(
            listOf("/system/bin/settings", "list", "--user", userId, "secure"),
        )
        if (!listOutput.isNullOrBlank()) {
            return parseSecureSettingsList(listOutput)
        }
        return AssistantSettingsState(
            assistant = readSecureSettingViaShell(userId, SETTING_ASSISTANT),
            voiceInteractionService = readSecureSettingViaShell(userId, SETTING_VOICE_INTERACTION_SERVICE),
            assistStructureEnabled = readSecureSettingViaShell(userId, SETTING_ASSIST_STRUCTURE_ENABLED),
            assistScreenshotEnabled = readSecureSettingViaShell(userId, SETTING_ASSIST_SCREENSHOT_ENABLED),
        )
    }

    private fun readSecureSettingViaShell(userId: String, key: String): String? =
        normalizeSettingsGetOutput(
            runShellCommandWithOutput(listOf("/system/bin/settings", "get", "--user", userId, "secure", key)),
        )

    private fun resolveGoogleVoiceInteractionComponent(): String? {
        val intent = Intent(ACTION_VOICE_INTERACTION_SERVICE).setPackage(GOOGLE_APP_PACKAGE)
        val services = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shellContext.packageManager.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            shellContext.packageManager.queryIntentServices(intent, 0)
        }
        val candidates = services
            .mapNotNull { it.serviceInfo }
            .map { ComponentName(it.packageName, it.name).flattenToString() }
        return selectGoogleVoiceInteractionComponent(candidates)
    }

    private fun applyGoogleAssistantFix(component: String) {
        val userId = (Process.myUid() / PER_USER_RANGE).toString()
        runShellCommand(
            listOf(
                "/system/bin/cmd",
                "role",
                "add-role-holder",
                "--user",
                userId,
                ROLE_ASSISTANT,
                GOOGLE_APP_PACKAGE,
            ),
        )

        val updates = listOf(
            SETTING_ASSISTANT to component,
            SETTING_VOICE_INTERACTION_SERVICE to component,
            SETTING_ASSIST_STRUCTURE_ENABLED to "1",
            SETTING_ASSIST_SCREENSHOT_ENABLED to "1",
        )
        for ((key, value) in updates) {
            check(
                runShellCommand(
                    listOf("/system/bin/settings", "put", "--user", userId, "secure", key, value),
                ),
            ) { "Failed to write secure setting $key" }
        }
    }

    private fun invokeVoiceInteractionSession(): Boolean {
        try {
            val binder = checkNotNull(SystemServiceHelper.getSystemService("voiceinteraction")) {
                "Android voice interaction service is unavailable"
            }
            val serviceType = Class.forName("com.android.internal.app.IVoiceInteractionManagerService")
            val stub = Class.forName("${serviceType.name}\$Stub")
            val service = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            val args = Bundle().apply {
                putLong("invocation_time_ms", SystemClock.elapsedRealtime())
                putInt("omni.entry_point", 1)
                putBoolean("micts_trigger", true)
            }
            // Сохраняем прежний запрос MiCTS. Проверяем сигнатуру, поскольку прошивки могут её переносить.
            val signature = arrayOf(IBinder::class.java, Bundle::class.java, Int::class.javaPrimitiveType!!)
            val withAttribution = try {
                serviceType.getMethod("showSessionFromSession", *signature, String::class.java)
            } catch (_: NoSuchMethodException) {
                null
            }
            val result = if (withAttribution != null) {
                withAttribution.invoke(service, null, args, 7, "hyperOS_home")
            } else {
                serviceType.getMethod("showSessionFromSession", *signature).invoke(service, null, args, 7)
            }
            return result == true
        } catch (e: ReflectiveOperationException) {
            val cause = (e as? InvocationTargetException)?.targetException ?: e
            throw IllegalStateException("${cause.javaClass.simpleName}: ${cause.message.orEmpty()}")
        }
    }

    private fun runShellCommand(command: List<String>, timeoutMs: Long = SHELL_COMMAND_TIMEOUT_MS): Boolean {
        var process: java.lang.Process? = null
        return try {
            val devNull = File("/dev/null")
            process = ProcessBuilder(command)
                .redirectOutput(devNull)
                .redirectError(devNull)
                .start()
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                false
            } else {
                process.exitValue() == 0
            }
        } catch (e: InterruptedException) {
            process?.destroyForcibly()
            Thread.currentThread().interrupt()
            throw IllegalStateException("Shell command interrupted", e)
        } catch (_: Exception) {
            process?.destroyForcibly()
            false
        }
    }

    private fun runShellCommandWithOutput(command: List<String>, timeoutMs: Long = SHELL_READ_TIMEOUT_MS): String? {
        var process: java.lang.Process? = null
        return try {
            process = ProcessBuilder(command)
                .redirectError(File("/dev/null"))
                .start()
            val stream = process.inputStream
            val buffer = ByteArrayOutputStream()
            val reader = Thread {
                try {
                    stream.use { it.copyTo(buffer) }
                } catch (_: Exception) {
                }
            }.apply {
                isDaemon = true
                start()
            }
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                reader.join(200L)
                null
            } else {
                reader.join(500L)
                if (process.exitValue() == 0) buffer.toString(Charsets.UTF_8.name()) else null
            }
        } catch (e: InterruptedException) {
            process?.destroyForcibly()
            Thread.currentThread().interrupt()
            throw IllegalStateException("Shell command interrupted", e)
        } catch (_: Exception) {
            process?.destroyForcibly()
            null
        }
    }

    private companion object {
        const val ACTION_VOICE_INTERACTION_SERVICE = "android.service.voice.VoiceInteractionService"
        const val ROLE_ASSISTANT = "android.app.role.ASSISTANT"
        const val SETTING_ASSISTANT = "assistant"
        const val SETTING_VOICE_INTERACTION_SERVICE = "voice_interaction_service"
        const val SETTING_ASSIST_STRUCTURE_ENABLED = "assist_structure_enabled"
        const val SETTING_ASSIST_SCREENSHOT_ENABLED = "assist_screenshot_enabled"
        const val PER_USER_RANGE = 100_000
        const val SHELL_COMMAND_TIMEOUT_MS = 1_000L
        const val SHELL_READ_TIMEOUT_MS = 2_000L
    }

    override fun destroy() {
        check(Binder.getCallingUid() == Process.SHELL_UID)
        exitProcess(0)
    }

    private fun enforceAppCaller(): UserHandle =
        requireShortcutCaller(context.applicationInfo.uid, Binder.getCallingUid())
}

/**
 * Проверяет UID DuoPress и возвращает профиль приложения, а не процесса shell.
 *
 * @param appUid UID DuoPress из контекста, предоставленного Shizuku.
 * @param callingUid UID отправителя текущего Binder-вызова.
 * @return профиль, в котором установлена вызывающая копия DuoPress.
 */
internal fun requireShortcutCaller(appUid: Int, callingUid: Int): UserHandle {
    if (appUid != callingUid) throw SecurityException("Shortcut service only accepts calls from DuoPress")
    return UserHandle.getUserHandleForUid(appUid)
}

/** Ограничивает размер ответа Binder, сохраняя пропорции и не передавая hardware bitmap. */
internal fun renderShortcutIcon(icon: Drawable?, sizePx: Int): Bitmap? {
    if (icon == null) return null
    val size = sizePx.coerceIn(1, 128)
    val width = icon.intrinsicWidth.takeIf { it > 0 } ?: size
    val height = icon.intrinsicHeight.takeIf { it > 0 } ?: size
    val scale = size.toDouble() / maxOf(width, height)
    val outWidth = (width * scale).roundToInt().coerceIn(1, size)
    val outHeight = (height * scale).roundToInt().coerceIn(1, size)
    return Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888).also {
        icon.setBounds(0, 0, outWidth, outHeight)
        icon.draw(Canvas(it))
    }
}
