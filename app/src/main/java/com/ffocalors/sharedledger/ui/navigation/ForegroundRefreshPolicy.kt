package com.ffocalors.sharedledger.ui.navigation

import com.ffocalors.sharedledger.ui.cache.SessionQueryCache

/**
 * 判断当前导航路由模板是否属于正在编辑/填写的表单页面。
 * 处于表单页面时，切后台返回或通道恢复应暂停自动刷新，避免打断用户输入。
 */
internal fun isFormRoute(routePattern: String?): Boolean = when (routePattern) {
    SharedLedgerRoutes.CREATE_ACTIVITY,
    SharedLedgerRoutes.JOIN_ACTIVITY,
    SharedLedgerRoutes.CREATE_SUB_ACTIVITY_PATTERN,
    SharedLedgerRoutes.NEW_EXPENSE_PATTERN,
    SharedLedgerRoutes.TRANSFER_PATTERN,
    SharedLedgerRoutes.PREPAYMENT_PATTERN -> true
    else -> false
}

internal data class ForegroundResumeAction(
    val isReturnFromBackground: Boolean,
    val elapsedMillis: Long,
    val shouldRefreshBrowse: Boolean,
    val shouldRefreshExchangeRates: Boolean,
    val shouldForceRealtimeDomains: Boolean,
)

/**
 * 追踪宿主 Activity 进入后台的时长，并按“3 分钟冷却 + 表单页免打扰”策略
 * 决定返回前台时是否触发静默刷新。
 */
internal class ForegroundRefreshTracker(
    private val browseCooldownMillis: Long = SessionQueryCache.FOREGROUND_REFRESH_COOLDOWN_MILLIS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private var backgroundedAtMillis: Long? = null

    fun onBackgrounded() {
        if (backgroundedAtMillis == null) {
            backgroundedAtMillis = clock()
        }
    }

    fun onResumed(isCurrentRouteForm: Boolean): ForegroundResumeAction {
        val stoppedAt = backgroundedAtMillis ?: return ForegroundResumeAction(
            isReturnFromBackground = false,
            elapsedMillis = 0L,
            shouldRefreshBrowse = false,
            shouldRefreshExchangeRates = false,
            shouldForceRealtimeDomains = false,
        )
        backgroundedAtMillis = null
        val elapsed = (clock() - stoppedAt).coerceAtLeast(0L)
        val cooledDown = elapsed >= browseCooldownMillis
        val allowBrowseRefresh = !isCurrentRouteForm && cooledDown
        return ForegroundResumeAction(
            isReturnFromBackground = true,
            elapsedMillis = elapsed,
            shouldRefreshBrowse = allowBrowseRefresh,
            shouldRefreshExchangeRates = !isCurrentRouteForm,
            shouldForceRealtimeDomains = allowBrowseRefresh,
        )
    }
}
