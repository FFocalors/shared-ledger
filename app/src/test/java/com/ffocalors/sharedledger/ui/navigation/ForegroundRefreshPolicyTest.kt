package com.ffocalors.sharedledger.ui.navigation

import com.ffocalors.sharedledger.ui.cache.SessionQueryCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundRefreshPolicyTest {
    @Test
    fun isFormRouteMatchesAllFormScreensOnly() {
        assertTrue(isFormRoute(SharedLedgerRoutes.CREATE_ACTIVITY))
        assertTrue(isFormRoute(SharedLedgerRoutes.JOIN_ACTIVITY))
        assertTrue(isFormRoute(SharedLedgerRoutes.CREATE_SUB_ACTIVITY_PATTERN))
        assertTrue(isFormRoute(SharedLedgerRoutes.NEW_EXPENSE_PATTERN))
        assertTrue(isFormRoute(SharedLedgerRoutes.TRANSFER_PATTERN))
        assertTrue(isFormRoute(SharedLedgerRoutes.PREPAYMENT_PATTERN))

        assertFalse(isFormRoute(SharedLedgerRoutes.HOME))
        assertFalse(isFormRoute(SharedLedgerRoutes.PERSONAL_INFO))
        assertFalse(isFormRoute(SharedLedgerRoutes.NORMAL_ACTIVITY_PATTERN))
        assertFalse(isFormRoute(SharedLedgerRoutes.LARGE_ACTIVITY_PATTERN))
        assertFalse(isFormRoute(SharedLedgerRoutes.LEDGER_UNIT_PATTERN))
        assertFalse(isFormRoute(SharedLedgerRoutes.FUND_RECORDS_PATTERN))
        assertFalse(isFormRoute(SharedLedgerRoutes.EXPENSE_DETAIL_PATTERN))
        assertFalse(isFormRoute(SharedLedgerRoutes.TRANSFER_DETAIL_PATTERN))
        assertFalse(isFormRoute(SharedLedgerRoutes.FINAL_SETTLEMENT_PATTERN))
        assertFalse(isFormRoute(null))
    }

    @Test
    fun trackerSkipsInitialResumeAndShortBackgroundSwitchesAndRespectsFormRoutes() {
        var now = 1_000L
        val tracker = ForegroundRefreshTracker(
            browseCooldownMillis = SessionQueryCache.FOREGROUND_REFRESH_COOLDOWN_MILLIS,
            clock = { now },
        )

        // 首次启动 ON_RESUME 不视为后台返回
        val initial = tracker.onResumed(isCurrentRouteForm = false)
        assertFalse(initial.isReturnFromBackground)
        assertFalse(initial.shouldRefreshBrowse)
        assertFalse(initial.shouldForceRealtimeDomains)

        // 切后台 2 分钟（小于 3 分钟冷却期）返回浏览页：零刷新
        tracker.onBackgrounded()
        now += 120_000L
        val shortReturn = tracker.onResumed(isCurrentRouteForm = false)
        assertTrue(shortReturn.isReturnFromBackground)
        assertEquals(120_000L, shortReturn.elapsedMillis)
        assertFalse(shortReturn.shouldRefreshBrowse)
        assertFalse(shortReturn.shouldForceRealtimeDomains)
        assertTrue(shortReturn.shouldRefreshExchangeRates)

        // 切后台 5 分钟返回表单页：暂停所有自动刷新
        tracker.onBackgrounded()
        now += 300_000L
        val formReturn = tracker.onResumed(isCurrentRouteForm = true)
        assertTrue(formReturn.isReturnFromBackground)
        assertFalse(formReturn.shouldRefreshBrowse)
        assertFalse(formReturn.shouldForceRealtimeDomains)
        assertFalse(formReturn.shouldRefreshExchangeRates)

        // 切后台刚好满 3 分钟返回浏览页：允许静默刷新
        tracker.onBackgrounded()
        now += SessionQueryCache.FOREGROUND_REFRESH_COOLDOWN_MILLIS
        val cooledBrowseReturn = tracker.onResumed(isCurrentRouteForm = false)
        assertTrue(cooledBrowseReturn.isReturnFromBackground)
        assertTrue(cooledBrowseReturn.shouldRefreshBrowse)
        assertTrue(cooledBrowseReturn.shouldForceRealtimeDomains)
        assertTrue(cooledBrowseReturn.shouldRefreshExchangeRates)
    }
}
