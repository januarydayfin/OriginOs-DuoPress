package com.krayapp.duopress.platform

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import androidx.annotation.StringRes
import com.krayapp.duopress.R
import com.krayapp.duopress.SwipeEntryActivity

/** Варианты системного интента жеста; Android разрешает каждый независимо. */
enum class SwipeRoute(val action: String, @param:StringRes val title: Int) {
    Wallet(SwipeEntryActivity.ACTION_VIVO_SWIPE, R.string.handler_route_wallet),
    BaseApp("vivo.intent.action.NFC_BASEAPP_SWIPE_ACTIVITY", R.string.handler_route_base_app),
}

/** Наблюдаемый результат маршрутизации вызова Android, не результат проверки самой кнопки. */
sealed interface HandlerStatus {
    data object Loading : HandlerStatus
    data object ThisApp : HandlerStatus
    data class OtherApp(val packageName: String, val label: String) : HandlerStatus
    data object NoSpecificHandler : HandlerStatus
    data object Unavailable : HandlerStatus
}

data class HandlerCandidate(val packageName: String, val label: String)

/** Текущий результат разрешения интента и список конкретных обработчиков для диагностики. */
data class HandlerSnapshot(val status: HandlerStatus, val candidates: List<HandlerCandidate>)

/**
 * Результаты разрешения двух интентов средствами Android. Они не подтверждают срабатывание жеста.
 *
 * @property wallet состояние маршрута Vivo Wallet
 * @property baseApp состояние маршрута NFC Base App; `null`, пока маршрут не проверен
 */
data class HandlerRouting(
    val wallet: HandlerSnapshot = HandlerSnapshot(HandlerStatus.Loading, emptyList()),
    val baseApp: HandlerSnapshot? = null,
) {
    operator fun get(route: SwipeRoute): HandlerSnapshot? = when (route) {
        SwipeRoute.Wallet -> wallet
        SwipeRoute.BaseApp -> baseApp
    }
}

fun interface HandlerProbe {
    /** Читает состояние обоих маршрутов. Вызывается вне главного потока. */
    fun inspect(): HandlerRouting
}

/** Проверяет оба интента Vivo независимо через [PackageManager] для текущего варианта приложения. */
class AndroidHandlerProbe(context: Context) : HandlerProbe {
    private val appContext = context.applicationContext

    override fun inspect(): HandlerRouting = HandlerRouting(
        wallet = inspect(SwipeRoute.Wallet),
        baseApp = inspect(SwipeRoute.BaseApp),
    )

    private fun inspect(route: SwipeRoute): HandlerSnapshot {
        val pm = appContext.packageManager
        val intent = Intent(route.action).addCategory(Intent.CATEGORY_DEFAULT)
        return try {
            val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.candidate(pm)
            val candidates = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.candidate(pm) }
            classifyHandler(appContext.packageName, resolved, candidates)
        } catch (_: SecurityException) {
            HandlerSnapshot(HandlerStatus.Unavailable, emptyList())
        }
    }

    private fun ResolveInfo.candidate(pm: PackageManager): HandlerCandidate? {
        val packageName = activityInfo?.packageName ?: return null
        return HandlerCandidate(packageName, loadLabel(pm)?.toString()?.takeIf(String::isNotBlank) ?: packageName)
    }
}

internal fun classifyHandler(
    ownPackage: String,
    resolved: HandlerCandidate?,
    candidates: List<HandlerCandidate>,
): HandlerSnapshot {
    val concrete = resolved?.takeIf(HandlerCandidate::isConcrete)
    val registered = candidates.filter(HandlerCandidate::isConcrete)
    val status = when {
        concrete?.packageName == ownPackage -> HandlerStatus.ThisApp
        concrete != null -> HandlerStatus.OtherApp(concrete.packageName, concrete.label)
        registered.isNotEmpty() -> HandlerStatus.NoSpecificHandler
        else -> HandlerStatus.Unavailable
    }
    return HandlerSnapshot(status, registered)
}

private fun HandlerCandidate.isConcrete(): Boolean =
    packageName.isNotBlank() && packageName != "android" && !packageName.contains("resolver", ignoreCase = true)
