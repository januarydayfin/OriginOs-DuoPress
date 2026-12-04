package com.krayapp.duopress.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** Открывает экран истории, если он предусмотрен прошивкой. */
fun openNotificationHistory(
    context: Context,
    canResolve: (Intent) -> Boolean = { it.resolveActivity(context.packageManager) != null },
    start: (Intent) -> Unit = context::startActivity,
): Boolean {
    val intent = Intent("android.settings.NOTIFICATION_HISTORY")
        .setPackage("com.android.settings")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        if (!canResolve(intent)) false
        else {
            start(intent)
            true
        }
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
