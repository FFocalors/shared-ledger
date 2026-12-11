package com.ffocalors.sharedledger.ui.activity

import com.ffocalors.sharedledger.data.activity.ActivityDetail
import com.ffocalors.sharedledger.data.activity.ActivityMember
import com.ffocalors.sharedledger.data.activity.ActivityPermissions
import com.ffocalors.sharedledger.data.activity.ActivityFailureKind
import com.ffocalors.sharedledger.data.activity.ActivityOperationException
import com.ffocalors.sharedledger.data.activity.ActivityRole
import com.ffocalors.sharedledger.data.activity.ActivitySummary
import com.ffocalors.sharedledger.data.activity.ActivityType
import com.ffocalors.sharedledger.data.activity.ActivityRepository
import com.ffocalors.sharedledger.data.activity.ActivityFinancialStatus
import com.ffocalors.sharedledger.data.activity.LedgerUnit
import com.ffocalors.sharedledger.data.activity.Participant
import com.ffocalors.sharedledger.data.activity.SubActivityLifecycleResult
import com.ffocalors.sharedledger.data.expense.ParticipantExpenseShareRepository
import com.ffocalors.sharedledger.data.expense.ParticipantExpenseShareSnapshot
import com.ffocalors.sharedledger.data.exchange.ExchangeRate
import com.ffocalors.sharedledger.data.exchange.ExchangeRateRepository
import com.ffocalors.sharedledger.data.exchange.ExchangeRateSyncStatus
import com.ffocalors.sharedledger.data.exchange.SupportedExchangeCurrency
import com.ffocalors.sharedledger.ui.components.ActivityCardUiModel
import com.ffocalors.sharedledger.ui.components.ActivityKind
import com.ffocalors.sharedledger.ui.components.ActivityStatus
import com.ffocalors.sharedledger.ui.screens.JoinActivityStatus
import com.ffocalors.sharedledger.ui.cache.InMemoryQuerySnapshotStore
import com.ffocalors.sharedledger.ui.cache.QueryCacheKey
import com.ffocalors.sharedledger.ui.cache.QueryCacheState
import com.ffocalors.sharedledger.ui.cache.SessionQueryCache
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun homeMappingUsesRealIdsAndActivityType() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply { activities = listOf(summary) }
        val viewModel = ActivityViewModel(repository, "user-1", FakeParticipantExpenseShareRepository())

        viewModel.loadHome()
        advanceUntilIdle()

        assertEquals("activity-1", viewModel.home.value.activities.single().activityId)
        assertEquals(com.ffocalors.sharedledger.ui.components.ActivityKind.Large, viewModel.home.value.activities.single().kind)
        assertFalse(viewModel.home.value.isLoading)
        assertFalse(viewModel.home.value.isRefreshing)

        viewModel.loadHome()
        advanceUntilIdle()
        assertFalse(viewModel.home.value.isLoading)
        assertFalse(viewModel.home.value.isRefreshing)
    }

    @Test
    fun duplicateCreateIsIgnoredWhileRequestIsInFlight() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val gate = CompletableDeferred<Result<ActivitySummary>>()
        val repository = FakeActivityRepository(summary).apply { createGate = gate }
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.createActivity("旅行", com.ffocalors.sharedledger.ui.components.ActivityKind.Large, false) {}
        viewModel.createActivity("旅行", com.ffocalors.sharedledger.ui.components.ActivityKind.Large, false) {}
        advanceUntilIdle()
        assertEquals(1, repository.createCalls.get())
        gate.complete(Result.success(summary))
        advanceUntilIdle()
        assertEquals("活动已创建", viewModel.message.value)
    }

    @Test
    fun forceRefreshReplacesPreviousUserHomeState() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val first = summary.copy(id = "activity-user-a", name = "A 的活动")
        val second = summary.copy(id = "activity-user-b", name = "B 的活动")
        val repositoryA = FakeActivityRepository(first).apply { activities = listOf(first) }
        val repositoryB = FakeActivityRepository(second).apply { activities = listOf(second) }
        val viewModelA = ActivityViewModel(repositoryA, "user-a", FakeParticipantExpenseShareRepository())
        val viewModelB = ActivityViewModel(repositoryB, "user-b", FakeParticipantExpenseShareRepository())

        viewModelA.loadHome()
        viewModelB.loadHome()
        advanceUntilIdle()

        assertEquals("activity-user-a", viewModelA.home.value.activities.single().activityId)
        assertEquals("activity-user-b", viewModelB.home.value.activities.single().activityId)

        repositoryB.activities = emptyList()
        viewModelB.refreshHome()
        advanceUntilIdle()
        assertTrue(viewModelB.home.value.activities.isEmpty())
        assertEquals("activity-user-a", viewModelA.home.value.activities.single().activityId)
    }

    @Test
    fun homeShareFailureIsRetryableErrorAndUnboundRemainsDistinct() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply { activities = listOf(summary) }
        val failingViewModel = ActivityViewModel(
            repository,
            "user-1",
            FakeParticipantExpenseShareRepository(Result.failure(IllegalStateException("network"))),
        )

        failingViewModel.loadHome()
        advanceUntilIdle()

        assertEquals("我的应承担金额加载失败，请重试", failingViewModel.home.value.errorMessage)
        assertTrue(failingViewModel.home.value.activities.isEmpty())

        val unboundViewModel = ActivityViewModel(
            repository,
            "user-1",
            FakeParticipantExpenseShareRepository(Result.success(ParticipantExpenseShareSnapshot.unbound())),
        )
        unboundViewModel.loadHome()
        advanceUntilIdle()

        assertTrue(unboundViewModel.home.value.errorMessage == null)
        assertTrue(!unboundViewModel.home.value.activities.single().amountAvailable)
        assertTrue(unboundViewModel.home.value.activities.single().totalAmount == null)
    }

    @Test
    fun forceRefreshReloadsFinancialStatusAfterReturningFromChild() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val zero = summary.copy(totalDebt = "0.0")
        val updated = summary.copy(totalDebt = "150.0")
        val repository = FakeActivityRepository(zero).apply {
            detailOverride = { if (detailCalls.get() == 1) detailFor(zero) else detailFor(updated) }
        }
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        assertEquals("0.0", viewModel.detail("activity-1").value.detail?.summary?.totalDebt)
        assertFalse(viewModel.detail("activity-1").value.isLoading)
        assertFalse(viewModel.detail("activity-1").value.isRefreshing)

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        assertEquals(1, repository.detailCalls.get())
        assertFalse(viewModel.detail("activity-1").value.isLoading)
        assertFalse(viewModel.detail("activity-1").value.isRefreshing)

        viewModel.loadDetail("activity-1", force = true)
        advanceUntilIdle()
        assertEquals("150.0", viewModel.detail("activity-1").value.detail?.summary?.totalDebt)
        assertEquals(2, repository.detailCalls.get())
        assertFalse(viewModel.detail("activity-1").value.isLoading)
        assertFalse(viewModel.detail("activity-1").value.isRefreshing)
    }

    @Test
    fun forceRefreshClearsRemovedActivityDetailButNetworkFailureKeepsCachedDetail() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary)
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        assertTrue(viewModel.detail("activity-1").value.detail != null)

        repository.detailResult = Result.failure(
            ActivityOperationException(
                "你没有权限执行此操作，或已不是活动成员",
                kind = ActivityFailureKind.PermissionDenied,
            ),
        )
        viewModel.loadDetail("activity-1", force = true)
        advanceUntilIdle()
        assertEquals(null, viewModel.detail("activity-1").value.detail)

        repository.detailResult = Result.success(repository.detailFor(summary))
        viewModel.loadDetail("activity-1", force = true)
        advanceUntilIdle()
        repository.detailResult = Result.failure(
            ActivityOperationException(
                "网络连接失败，请检查网络后重试",
                kind = ActivityFailureKind.Network,
            ),
        )
        viewModel.loadDetail("activity-1", force = true)
        advanceUntilIdle()
        assertTrue(viewModel.detail("activity-1").value.detail != null)
    }

    @Test
    fun confirmedDeleteRemovesHomeDetailAndScopedReadCachesWithoutRefreshingDeletedDetail() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply { activities = listOf(summary) }
        val cache = SessionQueryCache(refreshScope = this)
        val viewModel = ActivityViewModel(repository, "user-1", FakeParticipantExpenseShareRepository(), cache)

        viewModel.loadHome()
        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        val cachedKeys = listOf(
            "expense-query:user-1:activity:activity-1:CNY",
            "expense-query:user-1:detail:expense-1",
            "financial-query:list:activity-1",
            "financial-query:detail:activity-1:transfer-1",
            "financial-query:context:activity-1",
            "financial-query:preview:activity-1",
            "transfer-query:activity-1:TRANSFER",
            "attachment-query:activity-1:ledger:unit-1",
        )
        cachedKeys.forEach { key -> cache.getOrLoad(QueryCacheKey<String>(key)) { Result.success("old") } }

        var navigated = false
        viewModel.deleteActivity("activity-1") { navigated = true }
        advanceUntilIdle()

        assertEquals(1, repository.deleteCalls.get())
        assertTrue(navigated)
        assertEquals("活动已删除", viewModel.message.value)
        assertTrue(viewModel.home.value.activities.isEmpty())
        assertNull(viewModel.detail("activity-1").value.detail)
        cachedKeys.forEach { key -> assertEquals(QueryCacheState.Miss, cache.read(QueryCacheKey<String>(key)).state) }
    }

    @Test
    fun confirmedDeleteFiltersAStaleInFlightHomeRead() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply { activities = listOf(summary) }
        val viewModel = ActivityViewModel(repository, "user-1", FakeParticipantExpenseShareRepository())
        viewModel.loadHome()
        advanceUntilIdle()

        val gate = CompletableDeferred<Result<List<ActivitySummary>>>()
        repository.listGate = gate
        viewModel.refreshHome()
        runCurrent()
        viewModel.deleteActivity("activity-1")
        advanceUntilIdle()
        gate.complete(Result.success(listOf(summary)))
        advanceUntilIdle()

        assertTrue(viewModel.home.value.activities.isEmpty())
    }

    @Test
    fun deleteTransportFailureIsReportedAsUnknownAndDoesNotNavigate() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply {
            activities = listOf(summary)
            deleteResult = Result.failure(
                ActivityOperationException("network timeout", kind = ActivityFailureKind.Network),
            )
        }
        val viewModel = ActivityViewModel(repository, "user-1", FakeParticipantExpenseShareRepository())
        viewModel.loadHome()
        advanceUntilIdle()

        var navigated = false
        viewModel.deleteActivity("activity-1") { navigated = true }
        advanceUntilIdle()

        assertFalse(navigated)
        assertEquals("删除结果未知，请刷新活动列表确认", viewModel.message.value)
        assertEquals("activity-1", viewModel.home.value.activities.single().activityId)
    }

    @Test
    fun deniedActivityClearsItsScopedSessionReadCaches() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary)
        val cache = SessionQueryCache(refreshScope = this)
        val viewModel = ActivityViewModel(repository, "user-1", queryCache = cache)
        val keys = listOf(
            "expense-query:user-1:activity:activity-1:CNY",
            "financial-query:list:activity-1",
            "financial-query:detail:activity-1:transfer-1",
            "transfer-query:activity-1:TRANSFER",
            "attachment-query:activity-1:expense:expense-1",
        )
        keys.forEach { key -> cache.getOrLoad(QueryCacheKey<String>(key)) { Result.success("old") } }
        viewModel.loadDetail("activity-1")
        advanceUntilIdle()

        repository.detailResult = Result.failure(
            ActivityOperationException("无权访问活动", kind = ActivityFailureKind.PermissionDenied),
        )
        viewModel.loadDetail("activity-1", force = true)
        advanceUntilIdle()

        keys.forEach { key -> assertEquals(QueryCacheState.Miss, cache.read(QueryCacheKey<String>(key)).state) }
        assertNull(viewModel.detail("activity-1").value.detail)
    }

    @Test
    fun joinCanCompleteWithoutClaimingParticipant() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply {
            joinDetail = ActivityDetail(
                summary = summary,
                members = emptyList(),
                participants = emptyList(),
                ledgerUnits = emptyList(),
                currentUserRole = ActivityRole.Member,
                permissions = ActivityPermissions.forRole(ActivityRole.Member),
            )
        }
        val viewModel = ActivityViewModel(repository, "user-2")

        viewModel.joinActivity("12345678")
        advanceUntilIdle()
        assertEquals(JoinActivityStatus.ReadyToJoin, viewModel.join.value.status)
        assertTrue(viewModel.join.value.preview.participants.isEmpty())

        viewModel.completeJoinWithoutClaim()
        advanceUntilIdle()

        assertEquals(JoinActivityStatus.Joined, viewModel.join.value.status)
    }

    @Test
    fun creatorCanBindAnUnclaimedParticipantFromManagement() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary)
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        assertTrue(viewModel.managementState("activity-1")?.canBindParticipant == true)
        assertEquals("Alex", viewModel.managementState("activity-1")?.members?.single()?.name)
        assertEquals("未绑定参与人", viewModel.managementState("activity-1")?.members?.single()?.detail)

        viewModel.bindCurrentUser("activity-1", "p")
        advanceUntilIdle()

        assertEquals(1, repository.claimCalls.get())
        assertEquals("p", viewModel.managementState("activity-1")?.currentUserParticipantId)
        assertEquals("Alex", viewModel.managementState("activity-1")?.participants?.single()?.boundUserName)
        assertTrue(viewModel.isCurrentUserBound(viewModel.detail("activity-1").value.detail))
    }

    @Test
    fun settingsToggleKeepsTheLoadedActivityBaseCurrency() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val jpySummary = summary.copy(baseCurrency = "JPY")
        val repository = FakeActivityRepository(jpySummary)
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        viewModel.updateSettings("activity-1", "日本旅行", multiCurrency = true)
        advanceUntilIdle()

        assertEquals("JPY", repository.lastUpdatedBaseCurrency)
    }

    @Test
    fun managementStateExposesParticipantLockAndStructuredDebtState() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val locked = summary.copy(
            totalDebt = "0.00",
            participantsLockedAt = "2026-09-07T10:00:00Z",
        )
        val repository = FakeActivityRepository(locked)
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()

        val state = viewModel.managementState("activity-1")
        assertTrue(state?.participantListLocked == true)
        assertTrue(state?.participantListLockMessage?.contains("不能新增或删除") == true)
        assertTrue(state?.hasOutstandingDebt == false)

        viewModel.deleteParticipant("p", "activity-1")
        advanceUntilIdle()
        assertEquals(0, repository.deleteParticipantCalls.get())
        assertEquals("参与人名单已锁定，不能删除参与人", viewModel.message.value)
        viewModel.clearMessage()
        assertNull(viewModel.message.value)
    }

    @Test
    fun managementStateListsDeletedSubActivitiesAndDeleteRefreshesState() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val sub = LedgerUnit("sub-1", "activity-1", "门票", "sub_activity")
        val deleted = sub.copy(isDeleted = true, deletedAt = "2026-09-13T12:00:00Z", deletedBy = "user-2")
        val repository = FakeActivityRepository(summary).apply {
            detailOverride = {
                detailFor(summary).copy(ledgerUnits = listOf(sub), deletedLedgerUnits = listOf(deleted))
            }
        }
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        assertEquals("门票", viewModel.managementState("activity-1")?.deletedSubActivities?.single()?.name)

        var navigated = false
        viewModel.deleteSubActivity("activity-1", "sub-1") { navigated = true }
        advanceUntilIdle()
        assertEquals(1, repository.deleteSubActivityCalls.get())
        assertTrue(navigated)
        assertEquals("子活动已删除，可在活动管理中恢复", viewModel.message.value)
    }

    @Test
    fun restoreSubActivityUsesRepositoryAndRefreshesDetail() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val deleted = LedgerUnit("sub-1", "activity-1", "门票", "sub_activity", isDeleted = true)
        val repository = FakeActivityRepository(summary).apply {
            detailOverride = { detailFor(summary).copy(deletedLedgerUnits = listOf(deleted)) }
        }
        val viewModel = ActivityViewModel(repository, "user-1")
        viewModel.loadDetail("activity-1")
        advanceUntilIdle()

        viewModel.restoreSubActivity("activity-1", "sub-1")
        advanceUntilIdle()
        assertEquals(1, repository.restoreSubActivityCalls.get())
        assertEquals("子活动已恢复", viewModel.message.value)
    }

    @Test
    fun archivedManagementStateIsReadOnlyButExposesCreatorUnarchiveAction() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val archived = summary.copy(archivedAt = "2026-09-07T10:00:00Z")
        val repository = FakeActivityRepository(archived)
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.loadDetail("activity-1")
        advanceUntilIdle()

        val state = viewModel.managementState("activity-1")
        assertEquals(com.ffocalors.sharedledger.ui.screens.ActivityManagementStatus.Archived, state?.status)
        assertTrue(state?.showSettings == false)
        assertTrue(state?.canManageParticipants == false)
        assertTrue(state?.canManageMembers == false)
        assertTrue(state?.canBindParticipant == false)
        assertTrue(state?.canUnbindParticipant == false)
        assertTrue(state?.showTransferOwnershipAction == false)
        assertTrue(state?.showDeleteAction == false)
        assertTrue(state?.canArchiveActivity == false)
        assertTrue(state?.canUnarchiveActivity == true)

        viewModel.createSubActivity("activity-1", "不应创建", listOf("participant-1"))
        advanceUntilIdle()
        assertEquals(0, repository.createSubActivityCalls.get())

        viewModel.unarchiveActivity("activity-1")
        advanceUntilIdle()
        assertEquals(1, repository.unarchiveCalls.get())
    }

    @Test
    fun unboundUserCanBindAfterJoiningWithoutClaim() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val joinedDetail = ActivityDetail(
            summary = summary,
            members = listOf(ActivityMember("m-2", "user-2", "成员B", false)),
            participants = listOf(Participant("p-2", "activity-1", "成员B", 0)),
            ledgerUnits = emptyList(),
            currentUserRole = ActivityRole.Member,
            permissions = ActivityPermissions.forRole(ActivityRole.Member),
        )
        val repository = FakeActivityRepository(summary).apply {
            joinDetail = joinedDetail
            memberUserId = "user-2"
            memberDisplayName = "成员B"
            memberIsCreator = false
            memberParticipantId = "p-2"
        }
        val viewModel = ActivityViewModel(repository, "user-2")

        viewModel.joinActivity("12345678")
        advanceUntilIdle()
        viewModel.completeJoinWithoutClaim()
        advanceUntilIdle()
        viewModel.loadDetail("activity-1", force = true)
        advanceUntilIdle()
        assertTrue(viewModel.managementState("activity-1")?.canBindParticipant == true)

        viewModel.bindCurrentUser("activity-1", "p-2")
        advanceUntilIdle()

        assertEquals("p-2", repository.lastClaimedParticipantId)
    }

    @Test
    fun unboundUserDoesNotPassParticipantBusinessGate() {
        val detail = ActivityDetail(
            summary = summary,
            members = listOf(ActivityMember("m-2", "user-2", "成员B", false)),
            participants = listOf(Participant("p-2", "activity-1", "成员B", 0)),
            ledgerUnits = emptyList(),
            currentUserRole = ActivityRole.Member,
            permissions = ActivityPermissions.forRole(ActivityRole.Member),
        )

        assertTrue(!ActivityViewModel(FakeActivityRepository(summary), "user-2").isCurrentUserBound(detail))
    }

    @Test
    fun personalOverviewDetailFailureIsVisibleAndRetryCanLoadRealCounts() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply {
            activities = listOf(summary)
            lastClaimedParticipantId = "p"
            detailResult = Result.failure(
                ActivityOperationException(
                    "网络连接失败，请检查网络后重试",
                    kind = ActivityFailureKind.Network,
                ),
            )
        }
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.refreshPersonalOverview()
        advanceUntilIdle()

        assertNull(viewModel.personalOverview.value.overview)
        assertTrue(viewModel.personalOverview.value.errorMessage?.contains("日本旅行") == true)
        assertTrue(!viewModel.personalOverview.value.isLoading)

        repository.detailResult = Result.success(repository.detailFor(summary))
        viewModel.refreshPersonalOverview()
        advanceUntilIdle()

        assertEquals(1, viewModel.personalOverview.value.overview?.initiatedCount)
        assertEquals(1, viewModel.personalOverview.value.overview?.claimedIdentityCount)
        assertNull(viewModel.personalOverview.value.errorMessage)
        assertFalse(viewModel.personalOverview.value.isLoading)
        assertFalse(viewModel.personalOverview.value.isRefreshing)
    }

    @Test
    fun personalOverviewRefreshKeepsCachedRealDataAndShowsRefreshFailure() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply { activities = listOf(summary) }
        val viewModel = ActivityViewModel(repository, "user-1")
        viewModel.refreshPersonalOverview()
        advanceUntilIdle()
        val cachedOverview = viewModel.personalOverview.value.overview

        val refreshGate = CompletableDeferred<Result<List<ActivitySummary>>>()
        repository.listGate = refreshGate
        viewModel.refreshPersonalOverview()
        runCurrent()

        assertTrue(viewModel.personalOverview.value.isRefreshing)
        assertEquals(cachedOverview, viewModel.personalOverview.value.overview)

        refreshGate.complete(Result.failure(ActivityOperationException("网络连接失败，请检查网络后重试")))
        advanceUntilIdle()

        assertTrue(!viewModel.personalOverview.value.isRefreshing)
        assertEquals(cachedOverview, viewModel.personalOverview.value.overview)
        assertEquals("网络连接失败，请检查网络后重试", viewModel.personalOverview.value.errorMessage)
    }

    @Test
    fun personalOverviewRefreshReloadsActivitiesChangedSincePreviousEntry() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary)
        val viewModel = ActivityViewModel(repository, "user-1")

        viewModel.refreshPersonalOverview()
        advanceUntilIdle()
        assertEquals(0, viewModel.personalOverview.value.overview?.initiatedCount)

        repository.activities = listOf(summary)
        viewModel.refreshPersonalOverview()
        advanceUntilIdle()

        assertEquals(1, viewModel.personalOverview.value.overview?.initiatedCount)
    }

    @Test
    fun snapshotStoreSeedsHomeAndDetailWithoutNetworkAndCleansOnDeleteOrPermissionDenied() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val snapshotStore = InMemoryQuerySnapshotStore()
        val card = ActivityCardUiModel(
            name = "京都旅行",
            kind = ActivityKind.Large,
            participantCount = 1,
            status = ActivityStatus.InProgress,
            totalAmount = BigDecimal("100.0"),
            currencyCode = "CNY",
            updatedAt = "刚刚更新",
            activityId = "activity-1",
            amountAvailable = true,
        )
        val repository = FakeActivityRepository(summary).apply { activities = listOf(summary) }
        val storedAt = 10_000L
        snapshotStore.writeHome("user-1", listOf(card), storedAt)
        snapshotStore.writeActivityDetail("user-1", "activity-1", repository.detailFor(summary), storedAt)

        val cache = SessionQueryCache(
            ttlMillis = SessionQueryCache.APP_QUERY_TTL_MILLIS,
            clock = { 20_000L },
            refreshScope = this,
        )
        val viewModel = ActivityViewModel(
            repository = repository,
            currentUserId = "user-1",
            participantExpenseShareRepository = FakeParticipantExpenseShareRepository(),
            queryCache = cache,
            snapshotStore = snapshotStore,
        )

        // 构造完成首帧即可看到首页快照与详情快照，命中 10 分钟 TTL 零网络请求
        assertEquals("京都旅行", viewModel.home.value.activities.single().name)
        assertFalse(viewModel.home.value.isLoading)
        assertEquals("日本旅行", viewModel.detail("activity-1").value.detail?.summary?.name)
        viewModel.loadHome()
        viewModel.loadDetail("activity-1")
        advanceUntilIdle()
        assertEquals(0, repository.detailCalls.get())

        // 权限拒绝时立即清除本地快照
        repository.detailResult = Result.failure(
            ActivityOperationException("无权访问", kind = ActivityFailureKind.PermissionDenied),
        )
        viewModel.loadDetail("activity-1", force = true)
        advanceUntilIdle()
        assertNull(snapshotStore.readActivityDetail("user-1", "activity-1"))
        assertNull(snapshotStore.readHome("user-1"))
    }

    @Test
    fun loadPersonalOverviewReusesFreshCacheWhileRefreshAlwaysReloads() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val repository = FakeActivityRepository(summary).apply { activities = listOf(summary) }
        val cache = SessionQueryCache(
            ttlMillis = SessionQueryCache.APP_QUERY_TTL_MILLIS,
            clock = { 10_000L },
            refreshScope = this,
        )
        val viewModel = ActivityViewModel(repository, "user-1", queryCache = cache)

        viewModel.loadPersonalOverview()
        advanceUntilIdle()
        assertEquals(1, repository.detailCalls.get())

        viewModel.loadPersonalOverview()
        advanceUntilIdle()
        assertEquals(1, repository.detailCalls.get())

        viewModel.loadPersonalOverview(force = true)
        advanceUntilIdle()
        assertEquals(2, repository.detailCalls.get())
    }

    @Test
    fun exchangeRateSyncRespectsSixHourCooldownAndSameCurrencySkipsSync() = runTest(dispatcher) {
        Dispatchers.setMain(dispatcher)
        val exchangeRepo = FakeExchangeRateRepository()
        val viewModel = ActivityViewModel(
            repository = FakeActivityRepository(summary),
            currentUserId = "user-1",
            exchangeRateRepository = exchangeRepo,
        )
        advanceUntilIdle()
        assertEquals(listOf("USD"), viewModel.supportedCurrencies.value.map { it.code })

        // 同币种直接本地填充 1，不发同步请求
        viewModel.refreshExchangeRate("CNY", "CNY")
        advanceUntilIdle()
        assertEquals(0, exchangeRepo.syncCalls)
        assertEquals(BigDecimal.ONE, viewModel.exchangeRates.value["CNY:CNY"]?.rate)

        // 在 6 小时冷却期内，refreshExchangeRates(force = false) 不触发 syncExchangeRates
        exchangeRepo.shouldSync = false
        viewModel.refreshExchangeRates(force = false)
        advanceUntilIdle()
        assertEquals(0, exchangeRepo.syncCalls)

        // 冷却到期后触发一次 sync
        exchangeRepo.shouldSync = true
        viewModel.refreshExchangeRates(force = false)
        advanceUntilIdle()
        assertEquals(1, exchangeRepo.syncCalls)
    }

    private class FakeExchangeRateRepository : ExchangeRateRepository {
        var syncCalls = 0
        var shouldSync = false
        val currencies = listOf(SupportedExchangeCurrency("USD", "美元", null))

        override suspend fun listSupportedCurrencies() = Result.success(currencies)
        override suspend fun readCachedSupportedCurrencies() = Result.success(currencies)
        override suspend fun getRate(baseCurrency: String, quoteCurrency: String) =
            Result.success(ExchangeRate(baseCurrency, quoteCurrency, BigDecimal("7.1"), null, "ECB_REFERENCE"))
        override suspend fun readCachedRate(baseCurrency: String, quoteCurrency: String) =
            Result.success<ExchangeRate?>(null)
        override suspend fun readCachedRates(baseCurrency: String) = Result.success(emptyList<ExchangeRate>())
        override suspend fun getSyncStatus() = Result.success(ExchangeRateSyncStatus(null, null, null, null, null))
        override suspend fun syncExchangeRates(): Result<Unit> {
            syncCalls++
            return Result.success(Unit)
        }
        override suspend fun shouldSyncExchangeRates(cooldownMillis: Long, nowMillis: Long) = shouldSync
    }

    private val summary = ActivitySummary(
        id = "activity-1", name = "日本旅行", type = ActivityType.Large, joinCode = "12345678",
        baseCurrency = "CNY", multiCurrencyEnabled = false, createdBy = "user-1", archivedAt = null,
        participantCount = 1, participantNames = listOf("Alex"), status = ActivityFinancialStatus.Active,
        totalDebt = "0.0", totalPrepayment = "0.0",
    )

    private class FakeActivityRepository(
        private val defaultSummary: ActivitySummary,
    ) : ActivityRepository {
        var activities: List<ActivitySummary> = emptyList()
        var listGate: CompletableDeferred<Result<List<ActivitySummary>>>? = null
        var createGate: CompletableDeferred<Result<ActivitySummary>>? = null
        var joinDetail: ActivityDetail? = null
        val createCalls = AtomicInteger()
        val claimCalls = AtomicInteger()
        val createSubActivityCalls = AtomicInteger()
        val unarchiveCalls = AtomicInteger()
        val detailCalls = AtomicInteger()
        var detailOverride: (() -> ActivityDetail)? = null
        var detailResult: Result<ActivityDetail>? = null
        var lastClaimedParticipantId: String? = null
        var memberUserId: String = "user-1"
        var memberDisplayName: String = "Alex"
        var memberIsCreator: Boolean = true
        var memberParticipantId: String = "p"
        var lastUpdatedBaseCurrency: String? = null
        val deleteParticipantCalls = AtomicInteger()
        val deleteSubActivityCalls = AtomicInteger()
        val restoreSubActivityCalls = AtomicInteger()
        val deleteCalls = AtomicInteger()
        var deleteResult: Result<Unit> = Result.success(Unit)
        override suspend fun listActivities() = listGate?.await() ?: Result.success(activities)
        override suspend fun getActivity(activityId: String): Result<ActivityDetail> {
            detailCalls.incrementAndGet()
            return detailResult ?: Result.success(detailOverride?.invoke() ?: detailFor(defaultSummary, activityId))
        }

        fun detailFor(summary: ActivitySummary, activityId: String = summary.id) = ActivityDetail(
            summary,
            listOf(ActivityMember("m", memberUserId, memberDisplayName, memberIsCreator, lastClaimedParticipantId)),
            listOf(Participant(memberParticipantId, activityId, "Alex", 0, lastClaimedParticipantId, lastClaimedParticipantId?.let { "Alex" })),
            listOf(LedgerUnit("u", activityId, "日本旅行", "root")),
            ActivityRole.Creator,
            ActivityPermissions.forRole(ActivityRole.Creator),
        )
        override suspend fun createActivity(name: String, type: ActivityType, baseCurrency: String, multiCurrencyEnabled: Boolean): Result<ActivitySummary> {
            createCalls.incrementAndGet()
            return createGate?.await() ?: Result.success(defaultSummary)
        }
        override suspend fun joinActivity(joinCode: String) = Result.success(joinDetail ?: getActivity("activity-1").getOrThrow())
        override suspend fun createParticipant(activityId: String, name: String) = Result.success(Participant("p", activityId, name, 0))
        override suspend fun claimParticipant(activityId: String, participantId: String): Result<Unit> {
            claimCalls.incrementAndGet()
            lastClaimedParticipantId = participantId
            return Result.success(Unit)
        }
        override suspend fun unclaimParticipant(activityId: String) = Result.success(Unit)
        override suspend fun deleteParticipant(participantId: String): Result<Unit> {
            deleteParticipantCalls.incrementAndGet()
            return Result.success(Unit)
        }
        override suspend fun createSubActivity(activityId: String, name: String, participantIds: List<String>): Result<LedgerUnit> {
            createSubActivityCalls.incrementAndGet()
            return Result.success(LedgerUnit("u2", activityId, name, "sub_activity", participantScopeIds = participantIds.toSet(), participantScopeConfigured = true))
        }
        override suspend fun updateSettings(activityId: String, name: String, baseCurrency: String, multiCurrencyEnabled: Boolean): Result<Unit> {
            lastUpdatedBaseCurrency = baseCurrency
            return Result.success(Unit)
        }
        override suspend fun archiveActivity(activityId: String) = Result.success(Unit)
        override suspend fun unarchiveActivity(activityId: String): Result<Unit> {
            unarchiveCalls.incrementAndGet()
            return Result.success(Unit)
        }
        override suspend fun deleteActivity(activityId: String): Result<Unit> {
            deleteCalls.incrementAndGet()
            return deleteResult
        }
        override suspend fun deleteSubActivity(subActivityId: String): Result<SubActivityLifecycleResult> {
            deleteSubActivityCalls.incrementAndGet()
            return Result.success(SubActivityLifecycleResult(subActivityId, "activity-1", true, true, 2L))
        }
        override suspend fun restoreSubActivity(subActivityId: String): Result<SubActivityLifecycleResult> {
            restoreSubActivityCalls.incrementAndGet()
            return Result.success(SubActivityLifecycleResult(subActivityId, "activity-1", true, false, 3L))
        }
        override suspend fun removeMember(activityId: String, userId: String) = Result.success(Unit)
        override suspend fun transferCreator(activityId: String, newCreatorUserId: String) = Result.success(Unit)
    }
}

private class FakeParticipantExpenseShareRepository(
    private val result: Result<ParticipantExpenseShareSnapshot> = Result.success(
        ParticipantExpenseShareSnapshot(
            isBound = true,
            activityTotalBaseAmount = java.math.BigDecimal("100.0"),
            ledgerUnitTotals = emptyMap(),
            expenseTotals = emptyMap(),
        ),
    ),
) : ParticipantExpenseShareRepository {
    override suspend fun getForActivity(activityId: String, currentUserId: String) = result

    override suspend fun getForLedgerUnit(
        activityId: String,
        ledgerUnitId: String,
        currentUserId: String,
    ) = result
}
