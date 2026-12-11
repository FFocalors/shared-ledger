package com.ffocalors.sharedledger.ui.cache

import com.ffocalors.sharedledger.data.activity.ActivityCurrencyBalance
import com.ffocalors.sharedledger.data.activity.ActivityDetail
import com.ffocalors.sharedledger.data.activity.ActivityFinancialStatus
import com.ffocalors.sharedledger.data.activity.ActivityMember
import com.ffocalors.sharedledger.data.activity.ActivityPermissions
import com.ffocalors.sharedledger.data.activity.ActivityRole
import com.ffocalors.sharedledger.data.activity.ActivitySummary
import com.ffocalors.sharedledger.data.activity.ActivityType
import com.ffocalors.sharedledger.data.activity.LedgerUnit
import com.ffocalors.sharedledger.data.activity.Participant
import com.ffocalors.sharedledger.data.expense.ExpenseIconKey
import com.ffocalors.sharedledger.ui.components.ActivityCardUiModel
import com.ffocalors.sharedledger.ui.components.ActivityKind
import com.ffocalors.sharedledger.ui.components.ActivityStatus
import com.ffocalors.sharedledger.ui.components.ExpenseCardUiModel
import com.ffocalors.sharedledger.ui.components.ParticipantUiModel
import com.ffocalors.sharedledger.ui.expense.ExpenseListUiState
import com.ffocalors.sharedledger.ui.theme.AvatarBackground
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files

class LocalQuerySnapshotStoreTest {
    @Test
    fun diskSnapshotStoreRoundTripsHomeDetailAndExpensesAndRespectsUserIsolation() {
        val root = Files.createTempDirectory("snapshot-test").toFile()
        try {
            val store = DiskQuerySnapshotStore(root)
            val card = ActivityCardUiModel(
                name = "京都旅行",
                kind = ActivityKind.Large,
                participantCount = 2,
                status = ActivityStatus.InProgress,
                totalAmount = BigDecimal("256.50"),
                currencyCode = "JPY",
                updatedAt = "刚刚更新",
                participants = listOf(
                    ParticipantUiModel("张三", AvatarBackground.Bound("sage", "u1")),
                    ParticipantUiModel("李四", AvatarBackground.Unbound("p2")),
                ),
                activityId = "act-1",
                amountAvailable = true,
            )
            store.writeHome("user-a", listOf(card), 1_000L)

            val homeA = store.readHome("user-a")
            assertNotNull(homeA)
            assertEquals(1_000L, homeA!!.storedAtMillis)
            assertEquals(listOf(card), homeA.value)
            assertNull(store.readHome("user-b"))

            val detail = ActivityDetail(
                summary = ActivitySummary(
                    id = "act-1",
                    name = "京都旅行",
                    type = ActivityType.Large,
                    joinCode = "12345678",
                    baseCurrency = "JPY",
                    multiCurrencyEnabled = true,
                    createdBy = "user-a",
                    archivedAt = null,
                    participantCount = 2,
                    status = ActivityFinancialStatus.Active,
                    totalDebt = "100.00",
                    totalPrepayment = "50.00",
                    prepaymentBalancesByCurrency = listOf(ActivityCurrencyBalance("JPY", "50.00")),
                ),
                members = listOf(ActivityMember("m1", "user-a", "张三", true, "p1", "sage")),
                participants = listOf(Participant("p1", "act-1", "张三", 0, "user-a", "张三", "sage")),
                ledgerUnits = listOf(
                    LedgerUnit(
                        id = "unit-1",
                        activityId = "act-1",
                        name = "门票",
                        type = "sub_activity",
                        participantScopeIds = setOf("p1"),
                        participantScopeConfigured = true,
                    ),
                ),
                currentUserRole = ActivityRole.Creator,
                permissions = ActivityPermissions.forRole(ActivityRole.Creator),
            )
            store.writeActivityDetail("user-a", "act-1", detail, 2_000L)
            val readDetail = store.readActivityDetail("user-a", "act-1")
            assertEquals(detail, readDetail?.value)
            assertEquals(2_000L, readDetail?.storedAtMillis)

            val expenseState = ExpenseListUiState(
                isLoading = false,
                expenses = listOf(
                    ExpenseCardUiModel(
                        name = "清水寺门票",
                        amount = BigDecimal("800"),
                        currencyCode = "JPY",
                        payerName = "张三",
                        participantCount = 2,
                        time = "10:00",
                        expenseId = "exp-1",
                        iconKey = ExpenseIconKey.TICKET,
                    ),
                ),
                totalBaseAmount = BigDecimal("800"),
                participantBound = true,
                ledgerUnitTotals = mapOf("unit-1" to BigDecimal("800")),
                currencyCode = "JPY",
            )
            store.writeExpenseList("user-a", "activity:act-1", "JPY", expenseState, 3_000L, activityId = "act-1")
            val readExpenses = store.readExpenseList("user-a", "activity:act-1", "JPY", activityId = "act-1")
            assertEquals(expenseState, readExpenses?.value)

            store.removeExpenseScope("user-a", "act-1")
            assertNull(store.readExpenseList("user-a", "activity:act-1", "JPY", activityId = "act-1"))

            store.clearUser("user-a")
            assertNull(store.readHome("user-a"))
            assertNull(store.readActivityDetail("user-a", "act-1"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun diskSnapshotStorePrunesOldestDetailEntriesAndIgnoresCorruptJson() {
        val root = Files.createTempDirectory("snapshot-prune").toFile()
        try {
            val store = DiskQuerySnapshotStore(root, maxDetailEntries = 2, maxExpenseEntries = 2)
            fun makeDetail(id: String) = ActivityDetail(
                summary = ActivitySummary(
                    id = id, name = id, type = ActivityType.Normal, joinCode = "11111111",
                    baseCurrency = "CNY", multiCurrencyEnabled = false, createdBy = "u1", archivedAt = null,
                    participantCount = 1, status = ActivityFinancialStatus.Active, totalDebt = "0", totalPrepayment = "0",
                ),
                members = emptyList(),
                participants = emptyList(),
                ledgerUnits = emptyList(),
                currentUserRole = ActivityRole.Creator,
                permissions = ActivityPermissions.forRole(ActivityRole.Creator),
            )

            store.writeActivityDetail("u1", "a1", makeDetail("a1"), 10L)
            Thread.sleep(20)
            store.writeActivityDetail("u1", "a2", makeDetail("a2"), 20L)
            Thread.sleep(20)
            store.writeActivityDetail("u1", "a3", makeDetail("a3"), 30L)

            val details = listOf("a1", "a2", "a3").map { it to store.readActivityDetail("u1", it) }
            assertEquals(2, details.count { it.second != null })
            assertNotNull(store.readActivityDetail("u1", "a3"))

            // 损坏的首页快照会被静默清理并返回 null
            val userSubDir = root.listFiles()!!.single { it.isDirectory }
            val homeFile = File(userSubDir, "home.json")
            homeFile.writeText("{not-valid-json")
            assertNull(store.readHome("u1"))
            assertFalse(homeFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun sessionQueryCacheSeedRespectsFreshnessAndExistingEntries() {
        var now = 100_000L
        val cache = SessionQueryCache(
            ttlMillis = SessionQueryCache.APP_QUERY_TTL_MILLIS,
            clock = { now },
        )
        val freshKey = QueryCacheKey<String>("fresh")
        assertTrue(cache.seed(freshKey, "from-disk", storedAtMillis = 50_000L))
        assertEquals(QueryCacheState.Fresh, cache.read(freshKey).state)
        assertEquals("from-disk", cache.read(freshKey).value)
        assertFalse(cache.seed(freshKey, "should-not-overwrite", storedAtMillis = 99_000L))

        val staleKey = QueryCacheKey<String>("stale")
        now = 1_000_000L
        assertTrue(cache.seed(staleKey, "old-disk", storedAtMillis = 100_000L))
        assertEquals(QueryCacheState.Stale, cache.read(staleKey).state)
        assertEquals("old-disk", cache.read(staleKey).value)
    }
}
