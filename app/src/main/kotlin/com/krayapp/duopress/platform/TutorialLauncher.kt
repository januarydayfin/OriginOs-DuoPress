package com.krayapp.duopress.platform

import android.content.Intent
import android.net.Uri
import android.provider.Settings

internal const val VIVO_WALLET_PACKAGE = "com.vivo.wallet"

private const val VIVO_WALLET_SEARCH_URL =
    "https://www.google.com/search?q=vivo%20%E9%92%B1%E5%8C%85%20apk%20download"

/** Создаёт intent открытия общих настроек смартфона для первого шага туториала. */
internal fun tutorialSettingsIntent(): Intent = Intent(Settings.ACTION_SETTINGS)

/**
 * Запускает vivo 钱包, а при его отсутствии или ошибке запуска открывает поиск APK в Google.
 *
 * @param walletLaunchIntent поиск launch intent для установленного приложения.
 * @param start безопасная попытка открыть внешний экран.
 * @return удалось ли открыть приложение или страницу поиска.
 */
internal fun openVivoWalletOrSearch(
    walletLaunchIntent: () -> Intent?,
    start: (Intent) -> Boolean,
): Boolean {
    walletLaunchIntent()?.let { if (start(it)) return true }
    return start(Intent(Intent.ACTION_VIEW, Uri.parse(VIVO_WALLET_SEARCH_URL)))
}
