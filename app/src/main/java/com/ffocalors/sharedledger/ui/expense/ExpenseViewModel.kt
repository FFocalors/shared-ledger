package com.ffocalors.sharedledger.ui.expense

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ffocalors.sharedledger.data.expense.CreateExpenseInput
import com.ffocalors.sharedledger.data.expense.Expense
import com.ffocalors.sharedledger.data.expense.ExpenseDetail
import com.ffocalors.sharedledger.data.expense.ExpenseIconKey
import com.ffocalors.sharedledger.data.expense.ExpenseErrorMapper
import com.ffocalors.sharedledger.data.expense.ExpenseOperationException
import com.ffocalors.sharedledger.data.expense.ExpenseRepository
import com.ffocalors.sharedledger.data.expense.ExpenseRepositoryFactory
import com.ffocalors.sharedledger.data.expense.ExpenseRepaymentProgress
import com.ffocalors.sharedledger.data.expense.ExpenseWriteResult
import com.ffocalors.sharedledger.data.expense.ExpenseWriteState
import com.ffocalors.sharedledger.data.expense.ParticipantExpenseShareRepository
import com.ffocalors.sharedledger.data.expense.ParticipantExpenseShareRepositoryFactory
import com.ffocalors.sharedledger.data.expense.ParticipantExpenseShareSnapshot
import com.ffocalors.sharedledger.data.expense.ExpenseSplitMethod
import com.ffocalors.sharedledger.data.expense.ManualSplitInput
import com.ffocalors.sharedledger.data.expense.PaymentInput
import com.ffocalors.sharedledger.data.expense.RefundExpenseInput
import com.ffocalors.sharedledger.data.expense.UpdateExpenseInput
import com.ffocalors.sharedledger.data.expense.UpdateExpensePresentationInput
import com.ffocalors.sharedledger.data.common.ReadFailureKind
import com.ffocalors.sharedledger.data.common.readFailureKind
import com.ffocalors.sharedledger.data.common.shouldRemoveCachedRead
import com.ffocalors.sharedledger.ui.components.ExpenseCardUiModel
import com.ffocalors.sharedledger.ui.screens.ExpenseDetailStatus
import com.ffocalors.sharedledger.ui.screens.ExpenseDetailUiState
import com.ffocalors.sharedledger.ui.screens.ExpenseRepaymentSummaryUiState
import com.ffocalors.sharedledger.ui.screens.ExpensePaymentUiState
import com.ffocalors.sharedledger.ui.screens.ExpenseSettlement
import com.ffocalors.sharedledger.ui.screens.ExpenseSplitMethodUi
import com.ffocalors.sharedledger.ui.screens.ExpenseSplitUiState
import com.ffocalors.sharedledger.ui.util.UiDateTimeFormatter
import com.ffocalors.sharedledger.ui.cache.QueryCacheKey
import com.ffocalors.sharedledger.ui.cache.QueryCacheState
import com.ffocalors.sharedledger.ui.cache.QuerySnapshotStore
import com.ffocalors.sharedledger.ui.cache.SessionQueryCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Instant

enum class ExpenseFormMode { Create, Edit, Refund }

data class ExpenseFormParticipant(
    val id: String,
    val name: String,
    val claimedUserId: String? = null,
    val avatarStyle: String? = null,
)

data class ExpenseFormDraft(
    val ledgerUnitId: String,
    val originalExpenseId: String? = null,
    val title: String,
    val amount: String,
    val currency: String,
    val fxRate: String,
    val payerIds: List<String>,
    val payerAmounts: Map<String, String>,
    val splitMethod: ExpenseSplitMethod,
    val manualSplitAmounts: Map<String, String>,
    val aaParticipantIds: List<String>,
    val occurredAt: String,
    val note: String,
    val iconKey: String = ExpenseIconKey.MONEY,
    val expenseVersion: Long? = null,
)

data class ExpenseListUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val expenses: List<ExpenseCardUiModel> = emptyList(),
    val totalBaseAmount: BigDecimal = BigDecimal.ZERO,
    val participantBound: Boolean = false,
    val ledgerUnitTotals: Map<String, BigDecimal> = emptyMap(),
    val currencyCode: String = "CNY",
    val errorMessage: String? = null,
    val failureKind: ReadFailureKind? = null,
)

data class ExpenseDetailRouteState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val detail: ExpenseDetail? = null,
    val errorMessage: String? = null,
    val actionMessage: String? = null,
    val failureKind: ReadFailureKind? = null,
)

data class ExpenseFormUiState(
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val submissionBlocked: Boolean = false,
    val writeState: ExpenseWriteState? = null,
)

class ExpenseViewModel(
    private val repository: ExpenseRepository,
    val currentUserId: String,
    private val shareRepository: ParticipantExpenseShareRepository = ParticipantExpenseShareRepositoryFactory.create(),
    private val queryCache: SessionQueryCache = SessionQueryCache(),
    private val snapshotStore: QuerySnapshotStore? = null,
    private val snapshotDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val listStates = mutableMapOf<String, MutableStateFlow<ExpenseListUiState>>()
    private val detailStates = mutableMapOf<String, MutableStateFlow<ExpenseDetailRouteState>>()
    private val _form = MutableStateFlow(ExpenseFormUiState())
    val form: StateFlow<ExpenseFormUiState> = _form.asStateFlow()

    fun listState(scopeKey: String): StateFlow<ExpenseListUiState> =
        listStates.getOrPut(scopeKey) { MutableStateFlow(ExpenseListUiState()) }.asStateFlow()

    fun detailState(expenseId: String): StateFlow<ExpenseDetailRouteState> =
        detailStates.getOrPut(expenseId) { MutableStateFlow(ExpenseDetailRouteState()) }.asStateFlow()

    fun loadByActivity(activityId: String, force: Boolean = false, baseCurrency: String = "CNY") {
        val key = activityKey(activityId)
        val state = listStates.getOrPut(key) { MutableStateFlow(ExpenseListUiState()) }
        val cacheKey = listCacheKey(key, baseCurrency)
        var cached = queryCache.read(cacheKey)
        if (cached.state == QueryCacheState.Miss) {
            snapshotStore?.readExpenseList(currentUserId, key, baseCurrency, activityId)?.let { snapshot ->
                queryCache.seed(cacheKey, snapshot.value, snapshot.storedAtMillis)
                cached = queryCache.read(cacheKey)
            }
        }
        val cachedValue = cached.value
        if (!force && cached.state == QueryCacheState.Fresh && cachedValue != null) {
            state.value = cachedValue.copy(isLoading = false, isRefreshing = false)
            return
        }
        loadList(
            key = key,
            cacheKey = cacheKey,
            snapshotActivityId = activityId,
            snapshotScopeKey = key,
            cached = cached.value,
            expenseBlock = { repository.listByActivity(activityId, includeDeleted = true) },
            shareBlock = { shareRepository.getForActivity(activityId, currentUserId) },
            currencyCode = baseCurrency,
        )
    }

    fun loadByLedgerUnit(ledgerUnitId: String, force: Boolean = false) {
        loadByLedgerUnit("", ledgerUnitId, force, "CNY")
    }

    fun loadByLedgerUnit(
        activityId: String,
        ledgerUnitId: String,
        force: Boolean = false,
        baseCurrency: String = "CNY",
    ) {
        val key = ledgerKey(ledgerUnitId)
        val cacheScope = if (activityId.isBlank()) key else "activity:$activityId:$key"
        val state = listStates.getOrPut(key) { MutableStateFlow(ExpenseListUiState()) }
        val cacheKey = listCacheKey(cacheScope, baseCurrency)
        var cached = queryCache.read(cacheKey)
        if (cached.state == QueryCacheState.Miss) {
            snapshotStore?.readExpenseList(currentUserId, cacheScope, baseCurrency, activityId)?.let { snapshot ->
                queryCache.seed(cacheKey, snapshot.value, snapshot.storedAtMillis)
                cached = queryCache.read(cacheKey)
            }
        }
        val cachedValue = cached.value
        if (!force && cached.state == QueryCacheState.Fresh && cachedValue != null) {
            state.value = cachedValue.copy(isLoading = false, isRefreshing = false)
            return
        }
        loadList(
            key = key,
            cacheKey = cacheKey,
            snapshotActivityId = activityId,
            snapshotScopeKey = cacheScope,
            cached = cached.value,
            expenseBlock = { repository.listByLedgerUnit(ledgerUnitId, includeDeleted = true) },
            shareBlock = { shareRepository.getForLedgerUnit(activityId, ledgerUnitId, currentUserId) },
            currencyCode = baseCurrency,
        )
    }

    fun loadDetail(expenseId: String, force: Boolean = false) {
        val state = detailStates.getOrPut(expenseId) { MutableStateFlow(ExpenseDetailRouteState()) }
        val key = detailCacheKey(expenseId)
        val cached = queryCache.read(key)
        if (!force && cached.state == QueryCacheState.Fresh && cached.value != null) {
            state.value = ExpenseDetailRouteState(
                isLoading = false,
                isRefreshing = false,
                detail = cached.value,
            )
            return
        }
        // Keep an authoritative state already rendered by this route (for example the
        // server-confirmed delete result) ahead of a stale cache entry. Otherwise
        // an invalidated cache can briefly overwrite the new status while refreshing.
        val existing = state.value.detail ?: cached.value
        viewModelScope.launch {
            state.value = state.value.copy(
                isLoading = existing == null,
                isRefreshing = existing != null,
                detail = existing,
                errorMessage = null,
            )
            val actionMessage = state.value.actionMessage
            queryCache.getOrLoad(key, forceRefresh = true) { repository.getDetail(expenseId) }.fold(
                onSuccess = {
                    state.value = ExpenseDetailRouteState(
                        isLoading = false,
                        isRefreshing = false,
                        detail = it,
                        actionMessage = actionMessage,
                    )
                },
                onFailure = { error ->
                    val kind = error.readFailureKind()
                    if (kind.shouldRemoveCachedRead()) queryCache.remove(key)
                    state.value = ExpenseDetailRouteState(
                        isLoading = false,
                        isRefreshing = false,
                        detail = existing.takeUnless { kind.shouldRemoveCachedRead() },
                        errorMessage = userMessage(error),
                        actionMessage = actionMessage,
                        failureKind = kind,
                    )
                },
            )
        }
    }

    fun submit(
        mode: ExpenseFormMode,
        expenseId: String?,
        activityId: String,
        draft: ExpenseFormDraft,
        onSuccess: (String) -> Unit = {},
        presentationOnly: Boolean = false,
    ) {
        if (_form.value.isSubmitting || _form.value.submissionBlocked) return
        val validation = validate(draft, mode)
        if (validation != null) {
            _form.value = ExpenseFormUiState(errorMessage = validation)
            return
        }
        val input = draft.toInputs()
        _form.value = ExpenseFormUiState(isSubmitting = true)
        viewModelScope.launch {
            val result = when (mode) {
                ExpenseFormMode.Create -> repository.createWrite(input.create)
                ExpenseFormMode.Edit -> if (presentationOnly) {
                    repository.updatePresentationWrite(
                        UpdateExpensePresentationInput(
                            expenseId = requireNotNull(expenseId),
                            title = draft.title.trim(),
                            note = draft.note.trim().ifBlank { null },
                            iconKey = draft.iconKey,
                            expectedVersion = draft.expenseVersion,
                        ),
                    )
                } else {
                    repository.updateWrite(
                        UpdateExpenseInput(
                            expenseId = requireNotNull(expenseId),
                            ledgerUnitId = input.create.ledgerUnitId,
                            title = input.create.title,
                            originalAmount = input.create.originalAmount,
                            originalCurrency = input.create.originalCurrency,
                            fxRate = input.create.fxRate,
                            splitMethod = input.create.splitMethod,
                            payments = input.create.payments,
                            manualSplits = input.create.manualSplits,
                            aaParticipantIds = input.create.aaParticipantIds,
                            occurredAt = input.create.occurredAt,
                            note = input.create.note,
                            originalExpenseId = input.create.originalExpenseId,
                            iconKey = input.create.iconKey,
                        ),
                    )
                }
                ExpenseFormMode.Refund -> repository.refundWrite(
                    RefundExpenseInput(
                        ledgerUnitId = input.create.ledgerUnitId,
                        title = input.create.title,
                        amount = input.create.originalAmount,
                        originalCurrency = input.create.originalCurrency,
                        fxRate = input.create.fxRate,
                        splitMethod = input.create.splitMethod,
                        payments = input.create.payments,
                        manualSplits = input.create.manualSplits,
                        aaParticipantIds = input.create.aaParticipantIds,
                        occurredAt = input.create.occurredAt,
                        note = input.create.note,
                        originalExpenseId = input.create.originalExpenseId,
                        iconKey = input.create.iconKey,
                    ),
                )
            }
            when {
                result.isSuccess && result.value != null -> {
                    val mutation = result.value
                    _form.value = ExpenseFormUiState()
                    refreshAfterMutation(activityId, input.create.ledgerUnitId, expenseId ?: mutation.expenseId)
                    onSuccess(mutation.expenseId)
                }
                result.isCommitted && result.value != null -> {
                    // The RPC committed and returned the authoritative expense id. A failed
                    // follow-up read must not discard that id or block attachment upload.
                    val mutation = result.value
                    _form.value = ExpenseFormUiState(
                        errorMessage = result.errorMessage
                            ?: "账单已保存，但最新详情暂时无法刷新，请稍后刷新确认",
                        writeState = result.state,
                    )
                    refreshAfterMutation(activityId, input.create.ledgerUnitId, mutation.expenseId)
                    onSuccess(mutation.expenseId)
                }
                else -> _form.value = ExpenseFormUiState(
                    errorMessage = result.errorMessage ?: "账单写入失败",
                    submissionBlocked = result.isUnknown,
                    writeState = result.state,
                )
            }
        }
    }

    fun delete(expenseId: String) = mutateDetail(expenseId, "账单已作废") { repository.deleteWrite(expenseId) }

    fun clearFormError() { _form.value = ExpenseFormUiState() }

    /** Clears an ambiguous-write guard only after the caller has explicitly refreshed/confirmed. */
    fun recoverFromUnknownWrite(
        activityId: String,
        ledgerUnitId: String,
        expenseId: String? = null,
        onConfirmed: () -> Unit = {},
    ) {
        if (_form.value.writeState != ExpenseWriteState.UNKNOWN) return
        viewModelScope.launch {
            val confirmed = if (expenseId != null) {
                repository.getDetail(expenseId).isSuccess
            } else {
                repository.listByActivity(activityId, includeDeleted = true).isSuccess &&
                    repository.listByLedgerUnit(ledgerUnitId, includeDeleted = true).isSuccess
            }
            if (!confirmed) {
                _form.value = _form.value.copy(errorMessage = "刷新账单失败，请重试")
                return@launch
            }
            clearFormError()
            onConfirmed()
            if (expenseId != null) refreshAfterMutation(activityId, ledgerUnitId, expenseId)
            else {
                loadByActivity(activityId, force = true)
                loadByLedgerUnit(activityId, ledgerUnitId, force = true)
            }
        }
    }

    private fun mutateDetail(
        expenseId: String,
        successMessage: String,
        action: suspend () -> ExpenseWriteResult<com.ffocalors.sharedledger.data.expense.ExpenseMutationResult>,
    ) {
        if (_form.value.isSubmitting || _form.value.submissionBlocked) return
        _form.value = ExpenseFormUiState(isSubmitting = true)
        viewModelScope.launch {
            val result = action()
            if (result.isSuccess || (result.isCommitted && result.value != null)) {
                val committed = result.isCommitted
                val mutation = result.value
                _form.value = if (committed) {
                    ExpenseFormUiState(
                        errorMessage = result.errorMessage
                            ?: "账单已保存，但最新详情暂时无法刷新，请稍后刷新确认",
                        writeState = result.state,
                    )
                } else {
                    ExpenseFormUiState()
                }
                val current = detailStates[expenseId]?.value?.detail
                val confirmedDetail = current?.let { detail ->
                    mutation?.changed?.let { isDeleted ->
                        detail.copy(expense = detail.expense.copy(isDeleted = isDeleted, version = mutation.version))
                    }
                }
                if (confirmedDetail != null) {
                    detailStates.getOrPut(expenseId) { MutableStateFlow(ExpenseDetailRouteState()) }.value =
                        detailStates[expenseId]!!.value.copy(
                            detail = confirmedDetail,
                            errorMessage = null,
                        )
                }
                if (current != null) refreshAfterMutation(current.ledgerUnit.activityId, current.expense.ledgerUnitId, expenseId)
                detailStates.getOrPut(expenseId) { MutableStateFlow(ExpenseDetailRouteState()) }.value =
                    detailStates[expenseId]!!.value.copy(
                        actionMessage = if (committed) {
                            result.errorMessage ?: "账单已保存，但最新详情暂时无法刷新，请稍后刷新确认"
                        } else {
                            successMessage
                        },
                    )
                loadDetail(expenseId, force = true)
            } else {
                _form.value = ExpenseFormUiState(
                    errorMessage = result.errorMessage ?: "账单操作失败",
                    submissionBlocked = result.isUnknown,
                    writeState = result.state,
                )
                detailStates.getOrPut(expenseId) { MutableStateFlow(ExpenseDetailRouteState()) }.value =
                    detailStates[expenseId]!!.value.copy(actionMessage = result.errorMessage ?: "账单操作失败")
            }
        }
    }

    private fun refreshAfterMutation(activityId: String, ledgerUnitId: String, expenseId: String) {
        queryCache.invalidatePrefix("expense-query:$currentUserId:")
        queryCache.invalidatePrefix("activity-query:$currentUserId:")
        val currencyCode = listStates[activityKey(activityId)]?.value?.currencyCode ?: "CNY"
        loadByActivity(activityId, force = true, baseCurrency = currencyCode)
        loadByLedgerUnit(activityId, ledgerUnitId, force = true, baseCurrency = currencyCode)
        detailStates[expenseId]?.let { loadDetail(expenseId, force = true) }
    }

    private fun loadList(
        key: String,
        cacheKey: QueryCacheKey<ExpenseListUiState>,
        snapshotActivityId: String,
        snapshotScopeKey: String,
        cached: ExpenseListUiState?,
        expenseBlock: suspend () -> Result<List<Expense>>,
        shareBlock: suspend () -> Result<ParticipantExpenseShareSnapshot>,
        currencyCode: String,
    ) {
        val state = listStates[key] ?: return
        viewModelScope.launch {
            val existing = cached ?: state.value
            state.value = existing.copy(
                isLoading = existing.expenses.isEmpty(),
                isRefreshing = existing.expenses.isNotEmpty(),
                errorMessage = null,
            )
            val result = queryCache.getOrLoad(cacheKey, forceRefresh = true) {
                val (expensesResult, sharesResult) = supervisorScope {
                    val expensesRequest = async {
                        try {
                            expenseBlock()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            Result.failure(error)
                        }
                    }
                    val sharesRequest = async {
                        try {
                            shareBlock()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            Result.failure(error)
                        }
                    }
                    val expensesResult = expensesRequest.await()
                    if (expensesResult.isFailure) {
                        // Preserve the historical expense-first error and stop the now-useless
                        // share read before returning the failed list request.
                        sharesRequest.cancel()
                        expensesResult to Result.failure(expensesResult.exceptionOrNull()!!)
                    } else {
                        expensesResult to sharesRequest.await()
                    }
                }
                if (expensesResult.isFailure) return@getOrLoad Result.failure(expensesResult.exceptionOrNull()!!)
                if (sharesResult.isFailure) return@getOrLoad Result.failure(sharesResult.exceptionOrNull()!!)
                Result.success(expensesResult.getOrThrow().toListUiState(sharesResult.getOrThrow(), currencyCode))
            }
            result.fold(
                onSuccess = { loaded ->
                    state.value = loaded.copy(isLoading = false, isRefreshing = false)
                    snapshotStore?.let { store ->
                        val storedAt = queryCache.currentTimeMillis()
                        withContext(snapshotDispatcher) {
                            store.writeExpenseList(
                                userId = currentUserId,
                                scopeKey = snapshotScopeKey,
                                currencyCode = currencyCode,
                                state = loaded,
                                storedAtMillis = storedAt,
                                activityId = snapshotActivityId,
                            )
                        }
                    }
                },
                onFailure = { error ->
                    val kind = error.readFailureKind()
                    if (kind.shouldRemoveCachedRead()) {
                        queryCache.remove(cacheKey)
                        if (snapshotActivityId.isNotBlank()) {
                            snapshotStore?.removeExpenseScope(currentUserId, snapshotActivityId)
                        }
                        state.value = ExpenseListUiState(
                            isLoading = false,
                            isRefreshing = false,
                            currencyCode = currencyCode,
                            errorMessage = userMessage(error),
                            failureKind = kind,
                        )
                    } else {
                        state.value = state.value.copy(
                            isLoading = false,
                            isRefreshing = false,
                            errorMessage = userMessage(error),
                            failureKind = kind,
                        )
                    }
                },
            )
        }
    }

    private fun List<Expense>.toListUiState(
        shares: ParticipantExpenseShareSnapshot,
        currencyCode: String,
    ) = ExpenseListUiState(
        isLoading = false,
        expenses = map { expense ->
            expense.toExpenseCardUiModel(
                amount = shares.expenseTotals[expense.id] ?: BigDecimal.ZERO,
                currencyCode = currencyCode,
                amountAvailable = shares.isBound,
            )
        },
        totalBaseAmount = shares.activityTotalBaseAmount ?: BigDecimal.ZERO,
        participantBound = shares.isBound,
        ledgerUnitTotals = shares.ledgerUnitTotals,
        currencyCode = currencyCode,
    )

    private fun validate(draft: ExpenseFormDraft, mode: ExpenseFormMode): String? {
        if (draft.title.isBlank()) return "请输入消费名称"
        val amount = draft.amount.toDecimal() ?: return "请输入有效金额"
        if (amount <= BigDecimal.ZERO) return "金额必须大于 0"
        if (!draft.currency.matches(Regex("[A-Za-z]{3}"))) return "请输入 3 位币种代码"
        // FX is resolved and snapshotted by the server-owned auto-rate RPC.
        if (!runCatching { Instant.parse(draft.occurredAt.trim()) }.isSuccess) return "发生时间必须是有效的 ISO-8601 时间"
        if (draft.payerIds.isEmpty()) return "请选择至少一位付款人"
        val payerValues = draft.payerIds.map { draft.payerAmounts[it]?.toDecimal() }
        if (payerValues.any { it == null || it <= BigDecimal.ZERO }) return "每位付款人的金额必须大于 0"
        val payerTotal = payerValues.filterNotNull().sumOf { it }
        if (payerTotal.compareTo(amount) != 0) return "付款合计必须等于总金额"
        when (draft.splitMethod) {
            ExpenseSplitMethod.Manual -> {
                val invalidValue = draft.manualSplitAmounts.values.any { value ->
                    val parsed = value.toDecimal()
                    value.isNotBlank() && (parsed == null || parsed < BigDecimal.ZERO)
                }
                if (invalidValue) return "手动分摊金额必须为正数"
                val positiveSplits = draft.manualSplitAmounts.values.mapNotNull { it.toDecimal() }.filter { it > BigDecimal.ZERO }
                if (positiveSplits.isEmpty()) return "至少填写一项大于 0 的手动分摊"
                val splitTotal = positiveSplits.sumOf { it }
                if (splitTotal.compareTo(amount) != 0) return "手动分摊合计必须等于总金额"
            }
            ExpenseSplitMethod.Aa -> if (draft.aaParticipantIds.isEmpty()) return "请选择 AA 参与人"
        }
        return null
    }

    private data class Inputs(val create: CreateExpenseInput)

    private fun ExpenseFormDraft.toInputs(): Inputs {
        val amount = amount.toDecimal() ?: BigDecimal.ZERO
        val currency = currency.trim().uppercase()
        val fxRate = fxRate.toDecimal() ?: BigDecimal.ONE
        return Inputs(
            CreateExpenseInput(
                ledgerUnitId = ledgerUnitId,
                title = title.trim(),
                originalAmount = amount,
                originalCurrency = currency,
                fxRate = fxRate,
                splitMethod = splitMethod,
                payments = payerIds.mapNotNull { participantId ->
                    payerAmounts[participantId]?.toDecimal()?.takeIf { it > BigDecimal.ZERO }
                        ?.let { PaymentInput(participantId, it) }
                },
                manualSplits = if (splitMethod == ExpenseSplitMethod.Manual) {
                    manualSplitAmounts.mapNotNull { (participantId, value) ->
                        value.toDecimal()?.takeIf { it > BigDecimal.ZERO }
                            ?.let { ManualSplitInput(participantId, it) }
                    }
                } else {
                    emptyList()
                },
                aaParticipantIds = if (splitMethod == ExpenseSplitMethod.Aa) aaParticipantIds else emptyList(),
                occurredAt = occurredAt.trim(),
                note = note.trim().ifBlank { null },
                originalExpenseId = originalExpenseId,
                iconKey = ExpenseIconKey.normalize(iconKey),
            ),
        )
    }

    private fun String.toDecimal(): BigDecimal? = trim().toBigDecimalOrNull()
    private fun activityKey(id: String) = "activity:$id"
    private fun ledgerKey(id: String) = "ledger:$id"
    private fun listCacheKey(scopeKey: String, currencyCode: String) =
        QueryCacheKey<ExpenseListUiState>("expense-query:$currentUserId:$scopeKey:$currencyCode")
    private fun detailCacheKey(id: String) = QueryCacheKey<ExpenseDetail>("expense-query:$currentUserId:detail:$id")

    /** Called by the navigation/realtime bridge after an expense read-model change. */
    fun invalidateActivity(activityId: String? = null) {
        if (activityId.isNullOrBlank()) {
            queryCache.invalidatePrefix("expense-query:$currentUserId:")
            snapshotStore?.clearUser(currentUserId)
        } else {
            queryCache.invalidatePrefix("expense-query:$currentUserId:activity:$activityId")
            snapshotStore?.removeExpenseScope(currentUserId, activityId)
        }
    }

    /** Clears the injected session cache on sign-out/session destruction. */
    fun clearSessionCache() {
        queryCache.clear()
        snapshotStore?.clearUser(currentUserId)
    }

    private fun userMessage(error: Throwable): String =
        (error as? ExpenseOperationException)?.userMessage ?: ExpenseErrorMapper.toUserMessage(error)

    class Factory(
        private val repository: ExpenseRepository = ExpenseRepositoryFactory.create(),
        private val shareRepository: ParticipantExpenseShareRepository = ParticipantExpenseShareRepositoryFactory.create(),
        private val currentUserId: String,
        private val queryCache: SessionQueryCache = SessionQueryCache(),
        private val snapshotStore: QuerySnapshotStore? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ExpenseViewModel(repository, currentUserId, shareRepository, queryCache, snapshotStore) as T
    }
}

fun ExpenseDetail.toFormDraft(mode: ExpenseFormMode): ExpenseFormDraft {
    val payerAmounts = payments
        .groupingBy { it.participantId }
        .fold(BigDecimal.ZERO) { total, payment -> total + payment.amount }
        .mapValues { (_, amount) -> amount.abs() }
        .filterValues { it > BigDecimal.ZERO }
    val payerIds = payerAmounts.keys.toList()
    val splitAmounts = splits
        .associate { it.participantId to it.amount.abs() }
        .filterValues { it > BigDecimal.ZERO }
    return ExpenseFormDraft(
        ledgerUnitId = expense.ledgerUnitId,
        originalExpenseId = when (mode) {
            ExpenseFormMode.Edit -> expense.originalExpenseId
            ExpenseFormMode.Refund -> expense.id
            ExpenseFormMode.Create -> null
        },
        title = if (mode == ExpenseFormMode.Refund) "退款-${expense.title}" else expense.title,
        amount = expense.originalAmount.abs().toPlainString(),
        currency = expense.originalCurrency,
        fxRate = expense.fxRate.toPlainString(),
        payerIds = payerIds,
        payerAmounts = payerAmounts.mapValues { it.value.toPlainString() },
        splitMethod = expense.splitMethod,
        manualSplitAmounts = splitAmounts.mapValues { it.value.toPlainString() },
        aaParticipantIds = splitAmounts.keys.toList(),
        occurredAt = if (mode == ExpenseFormMode.Refund) Instant.now().toString() else expense.occurredAt,
        note = expense.note.orEmpty(),
        iconKey = ExpenseIconKey.normalize(expense.iconKey),
        expenseVersion = expense.version,
    )
}

internal fun Expense.toExpenseCardUiModel(
    amount: BigDecimal = originalAmount.abs(),
    currencyCode: String = originalCurrency,
    amountAvailable: Boolean = true,
) = ExpenseCardUiModel(
    name = title,
    amount = amount,
    currencyCode = currencyCode,
    payerName = payerNames?.let { names ->
        when (names.size) {
            0 -> null
            1 -> names.first()
            else -> "${names.first()}等${names.size}人"
        }
    },
    participantCount = splitParticipantCount,
    time = UiDateTimeFormatter.format(occurredAt),
    expenseId = id,
    amountAvailable = amountAvailable,
    isDeleted = isDeleted,
    iconKey = ExpenseIconKey.normalize(iconKey),
    financialLocked = financialLocked,
)

fun ExpenseDetail.toUiState(
    currentParticipantId: String? = null,
    activityParticipants: List<com.ffocalors.sharedledger.data.activity.Participant> = emptyList(),
): ExpenseDetailUiState {
    val names = participants.associateBy { it.id }
    val avatarParticipants = activityParticipants.associateBy { it.id }
    val nonZeroPayments = payments.filter { it.amount.compareTo(BigDecimal.ZERO) != 0 }
    val payerIds = nonZeroPayments.mapTo(mutableSetOf()) { it.participantId }
    val authoritativeProgress = repaymentProgress
    val progressByDebtor = authoritativeProgress.groupBy { it.debtorParticipantId }
    val hasAuthoritativeProgress = repaymentProgressAvailable
    val progressSummary = authoritativeProgress.toRepaymentSummary(expense.originalCurrency, baseCurrency, hasAuthoritativeProgress)
    val splitsByParticipant = splits.associateBy { it.participantId }
    val displayParticipantIds = if (hasAuthoritativeProgress) {
        // Keep every recorded split visible, including a payer's own share,
        // while adding a debt-only participant for refund/projection edge cases
        // where no current Split row exists.
        (splits.map { it.participantId } + progressByDebtor.keys).distinct()
    } else {
        splits.map { it.participantId }
    }
    return ExpenseDetailUiState(
        expenseId = expense.id,
        title = expense.title,
        merchant = "",
        amount = expense.baseAmount.abs().toPlainString(),
        currencyCode = baseCurrency,
        originalAmount = expense.originalAmount.abs().toPlainString(),
        originalCurrencyCode = expense.originalCurrency,
        occurredAt = UiDateTimeFormatter.format(expense.occurredAt),
        ledgerUnit = ledgerUnit.name,
        note = expense.note.orEmpty(),
        iconKey = ExpenseIconKey.normalize(expense.iconKey),
        payments = nonZeroPayments.map { payment ->
            ExpensePaymentUiState(
                participantId = payment.participantId,
                participant = names[payment.participantId]?.name ?: payment.participantId,
                amount = payment.amount.abs().toPlainString(),
                isCurrentUser = payment.participantId == currentParticipantId,
                claimedUserId = avatarParticipants[payment.participantId]?.claimedUserId,
                avatarStyle = avatarParticipants[payment.participantId]?.avatarStyle,
            )
        },
        splitMethod = when (expense.splitMethod) {
            ExpenseSplitMethod.Aa -> ExpenseSplitMethodUi.Aa
            ExpenseSplitMethod.Manual -> ExpenseSplitMethodUi.Manual
        },
        splits = displayParticipantIds.map { participantId ->
            val split = splitsByParticipant[participantId]
            val progress = progressByDebtor[participantId].orEmpty()
            val owedOriginal = progress.sumOfOrZero { it.owedOriginalAmount }
            val transferOriginal = progress.sumOfOrZero { it.settledTransferOriginalAmount }
            val prepaymentOriginal = progress.sumOfOrZero { it.prepaymentOriginalAmount }
            val reverseOriginal = progress.sumOfOrZero { it.reverseOffsetOriginalAmount }
            val remainingOriginal = progress.sumOfOrZero { it.remainingOriginalAmount }
            val remainingBase = progress.sumOfOrZero { it.remainingBaseAmount }
            val remainingDebt = if (hasAuthoritativeProgress) {
                remainingOriginal
            } else {
                debtSettlements
                    .filter { it.debtorParticipantId == participantId }
                    .fold(BigDecimal.ZERO) { total, debt -> total + debt.remainingAmount }
            }
            ExpenseSplitUiState(
                participantId = participantId,
                participant = names[participantId]?.name ?: participantId,
                owedAmount = if (hasAuthoritativeProgress) owedOriginal.toPlainString()
                else split?.amount?.abs()?.toPlainString().orEmpty(),
                settlement = if (remainingDebt <= BigDecimal.ZERO) ExpenseSettlement.Paid else ExpenseSettlement.Pending,
                paidAmount = if (hasAuthoritativeProgress) transferOriginal.toPlainString() else null,
                netAdvance = null,
                settledTransferAmount = transferOriginal.toPlainString().takeIf { hasAuthoritativeProgress },
                settledPrepaymentAmount = prepaymentOriginal.toPlainString().takeIf { hasAuthoritativeProgress },
                reverseOffsetAmount = reverseOriginal.toPlainString().takeIf { hasAuthoritativeProgress },
                remainingAmount = remainingOriginal.toPlainString().takeIf { hasAuthoritativeProgress },
                currencyCode = expense.originalCurrency,
                baseCurrencyCode = baseCurrency,
                baseRemainingAmount = remainingBase.toPlainString().takeIf { hasAuthoritativeProgress },
                isCurrentUser = participantId == currentParticipantId,
                isPayer = participantId in payerIds,
                claimedUserId = avatarParticipants[participantId]?.claimedUserId,
                avatarStyle = avatarParticipants[participantId]?.avatarStyle,
                shareAmount = split?.amount?.abs()?.toPlainString(),
                shareCurrencyCode = expense.originalCurrency,
            )
        },
        attachments = emptyList(),
        status = if (expense.isDeleted) ExpenseDetailStatus.Deleted else ExpenseDetailStatus.Active,
        isSettled = if (hasAuthoritativeProgress) {
            authoritativeProgress.all { it.remainingOriginalAmount <= BigDecimal.ZERO }
        } else {
            debtSettlements.isNotEmpty() && debtSettlements.all { it.remainingAmount <= BigDecimal.ZERO }
        },
        financialLocked = expense.financialLocked,
        repaymentSummary = progressSummary,
    )
}

private fun List<ExpenseRepaymentProgress>.toRepaymentSummary(
    originalCurrency: String,
    baseCurrency: String,
    loaded: Boolean,
): ExpenseRepaymentSummaryUiState {
    if (isEmpty() && !loaded) return ExpenseRepaymentSummaryUiState()
    return ExpenseRepaymentSummaryUiState(
        owedAmount = sumOfOrZero { it.owedOriginalAmount }.toPlainString(),
        settledTransferAmount = sumOfOrZero { it.settledTransferOriginalAmount }.toPlainString(),
        settledPrepaymentAmount = sumOfOrZero { it.prepaymentOriginalAmount }.toPlainString(),
        reverseOffsetAmount = sumOfOrZero { it.reverseOffsetOriginalAmount }.toPlainString(),
        remainingAmount = sumOfOrZero { it.remainingOriginalAmount }.toPlainString(),
        currencyCode = originalCurrency,
        baseCurrencyCode = baseCurrency,
        baseOwedAmount = sumOfOrZero { it.owedBaseAmount }.toPlainString(),
        baseSettledTransferAmount = sumOfOrZero { it.settledTransferBaseAmount }.toPlainString(),
        baseSettledPrepaymentAmount = sumOfOrZero { it.prepaymentBaseAmount }.toPlainString(),
        baseReverseOffsetAmount = sumOfOrZero { it.reverseOffsetBaseAmount }.toPlainString(),
        baseRemainingAmount = sumOfOrZero { it.remainingBaseAmount }.toPlainString(),
    )
}

private inline fun List<ExpenseRepaymentProgress>.sumOfOrZero(selector: (ExpenseRepaymentProgress) -> BigDecimal): BigDecimal =
    fold(BigDecimal.ZERO) { total, row -> total + selector(row) }
