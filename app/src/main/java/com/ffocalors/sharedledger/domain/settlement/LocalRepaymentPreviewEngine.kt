package com.ffocalors.sharedledger.domain.settlement

import com.ffocalors.sharedledger.data.transfer.SettlementAllocationMode
import com.ffocalors.sharedledger.data.transfer.SettlementPreview
import com.ffocalors.sharedledger.data.transfer.SettlementPreviewLine
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

/**
 * 单笔待清偿账单债务行（对应服务端 `list_repayment_candidates` 返回的行）。
 * 保持纯 Kotlin 结构以便脱离 Android 框架在端侧直接试算与单元测试。
 */
data class RepaymentDebtRow(
    val expenseId: String,
    val debtorParticipantId: String,
    val creditorParticipantId: String,
    val subActivityId: String? = null,
    val subActivityName: String? = null,
    val title: String? = null,
    val occurredAt: String? = null,
    val debtCurrency: String,
    val remainingOriginalAmount: BigDecimal,
    val remainingBaseAmount: BigDecimal,
    val financialVersion: Long? = null,
    val serverOrder: Int = 0,
) {
    val normalizedDebtCurrency: String
        get() = debtCurrency.trim().uppercase()
}

/**
 * 某一对债务人/债权人在本地试算所需的完整账务快照。
 */
data class RepaymentSnapshot(
    val activityId: String,
    val baseCurrency: String,
    val financialVersion: Long?,
    val fromParticipantId: String,
    val toParticipantId: String,
    val capByCurrency: Map<String, BigDecimal>,
    val debts: List<RepaymentDebtRow>,
    val allowEmptyDebtsFallback: Boolean = false,
)

sealed interface LocalRepaymentPreviewResult {
    data class Ready(val preview: SettlementPreview) : LocalRepaymentPreviewResult
    data class Rejected(val reason: Reason, val userMessage: String) : LocalRepaymentPreviewResult

    enum class Reason {
        INVALID_AMOUNT,
        BASE_CURRENCY_SCALE,
        MISSING_TARGETS,
        INELIGIBLE_TARGET,
        EXCEEDS_CAP,
        STALE_SNAPSHOT,
    }
}

/**
 * 本地还款试算引擎：严格复刻服务端 `private.build_expense_repayment_preview` 的校验顺序与贪心分配算法。
 */
object LocalRepaymentPreviewEngine {
    private val residualEpsilon = BigDecimal("0.00005")

    fun preview(
        snapshot: RepaymentSnapshot,
        amount: BigDecimal,
        currency: String,
        allocationMode: SettlementAllocationMode,
        targetExpenseIds: List<String>,
    ): LocalRepaymentPreviewResult {
        val base = snapshot.baseCurrency.trim().uppercase()
        val cur = currency.trim().uppercase().ifBlank { base }
        val isBase = cur == base

        // 1. 基础参数校验
        if (snapshot.fromParticipantId.isBlank() ||
            snapshot.toParticipantId.isBlank() ||
            snapshot.fromParticipantId == snapshot.toParticipantId ||
            amount <= BigDecimal.ZERO
        ) {
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.INVALID_AMOUNT,
                "请输入大于 0 的金额",
            )
        }
        if (cur.length != 3 || !cur.all { it in 'A'..'Z' }) {
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.INVALID_AMOUNT,
                "转账金额或参与人信息不符合规则",
            )
        }
        if (isBase && amount.compareTo(amount.setScale(1, RoundingMode.HALF_UP)) != 0) {
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.BASE_CURRENCY_SCALE,
                "基准币种金额最多保留 1 位小数",
            )
        }

        // 2. 快照内部版本一致性检查
        val expectedVersion = snapshot.financialVersion
        if (expectedVersion != null && expectedVersion > 0L) {
            val hasMismatchedRow = snapshot.debts.any { row ->
                row.financialVersion != null && row.financialVersion != expectedVersion
            }
            if (hasMismatchedRow) {
                return LocalRepaymentPreviewResult.Rejected(
                    LocalRepaymentPreviewResult.Reason.STALE_SNAPSHOT,
                    "账务数据已更新，正在刷新…",
                )
            }
        }

        // 3. 目标模式与可抵扣候选筛选
        val distinctTargets = targetExpenseIds.filter { it.isNotBlank() }.distinct()
        if (allocationMode == SettlementAllocationMode.TARGETED && distinctTargets.isEmpty()) {
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.MISSING_TARGETS,
                "请选择当前仍可抵扣的账单",
            )
        }

        val eligibleAll = snapshot.debts.filter { row ->
            (isBase || row.normalizedDebtCurrency == cur) &&
                row.remainingOriginalAmount > BigDecimal.ZERO &&
                (!isBase || row.remainingBaseAmount > BigDecimal.ZERO)
        }

        if (allocationMode == SettlementAllocationMode.TARGETED) {
            val eligibleIds = eligibleAll.mapTo(HashSet()) { it.expenseId }
            if (distinctTargets.any { it !in eligibleIds }) {
                return LocalRepaymentPreviewResult.Rejected(
                    LocalRepaymentPreviewResult.Reason.INELIGIBLE_TARGET,
                    "请选择当前仍可抵扣的账单",
                )
            }
        }

        // 4. 双边总额度上限与所选账单上限校验
        val normalizedCaps = snapshot.capByCurrency.entries.associate { (k, v) ->
            k.trim().uppercase() to v
        }
        val pairCap = normalizedCaps[cur]
        if (pairCap == null || pairCap <= BigDecimal.ZERO) {
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.EXCEEDS_CAP,
                "转账金额不能超过当前债务",
            )
        }
        if (amount > pairCap) {
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.EXCEEDS_CAP,
                "金额不能超过当前债务 ${pairCap.toPlainString()}",
            )
        }

        // 兼容未部署候选明细行或老旧测试桩的降级分支
        if (allocationMode == SettlementAllocationMode.FIFO &&
            snapshot.debts.isEmpty() &&
            snapshot.allowEmptyDebtsFallback
        ) {
            return LocalRepaymentPreviewResult.Ready(
                SettlementPreview(
                    activityId = snapshot.activityId,
                    fromParticipantId = snapshot.fromParticipantId,
                    toParticipantId = snapshot.toParticipantId,
                    currency = cur,
                    requestedAmount = amount,
                    allocationMode = allocationMode,
                    financialVersion = expectedVersion ?: 0L,
                    targetExpenseIds = targetExpenseIds,
                    lines = emptyList(),
                ),
            )
        }

        val targetSet = distinctTargets.toSet()
        val selectedRows = if (allocationMode == SettlementAllocationMode.FIFO) {
            eligibleAll
        } else {
            eligibleAll.filter { it.expenseId in targetSet }
        }

        fun paymentCurrencyAmount(row: RepaymentDebtRow): BigDecimal =
            if (isBase) row.remainingBaseAmount else row.remainingOriginalAmount

        val selectedCap = selectedRows.fold(BigDecimal.ZERO) { acc, row ->
            acc + paymentCurrencyAmount(row)
        }
        if (amount > selectedCap) {
            val effectiveCap = minOf(selectedCap, pairCap)
            val message = if (allocationMode == SettlementAllocationMode.TARGETED) {
                "金额不能超过所选账单的可抵扣金额 ${effectiveCap.toPlainString()}"
            } else {
                "金额不能超过当前债务 ${effectiveCap.toPlainString()}"
            }
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.EXCEEDS_CAP,
                message,
            )
        }

        // 5. 排序与贪心逐笔分配
        val sortedRows = selectedRows.sortedWith(debtRowComparator)
        var left = amount
        val lines = mutableListOf<SettlementPreviewLine>()

        for (row in sortedRows) {
            if (left <= BigDecimal.ZERO) break
            val pca = paymentCurrencyAmount(row)
            val rawTake = minOf(left, pca)
            val takePayment = if (isBase) {
                rawTake.setScale(1, RoundingMode.HALF_UP)
            } else {
                rawTake.setScale(4, RoundingMode.HALF_UP)
            }
            if (takePayment <= BigDecimal.ZERO) continue

            if (isBase) {
                val takeBase = takePayment.setScale(1, RoundingMode.HALF_UP)
                val remBase = (row.remainingBaseAmount - takeBase)
                    .max(BigDecimal.ZERO)
                    .setScale(1, RoundingMode.HALF_UP)
                val fullRow = takePayment.compareTo(pca) >= 0
                val sameCur = row.normalizedDebtCurrency == base
                val takeOrig: BigDecimal? = when {
                    fullRow -> row.remainingOriginalAmount
                    sameCur -> takeBase.setScale(4, RoundingMode.HALF_UP)
                    else -> null
                }
                val remOrig: BigDecimal? = when {
                    fullRow -> BigDecimal.ZERO.setScale(4)
                    sameCur -> remBase.setScale(4, RoundingMode.HALF_UP)
                    else -> null
                }
                lines += SettlementPreviewLine(
                    expenseId = row.expenseId,
                    amount = takeBase,
                    baseAmount = takeBase,
                    originalAmount = takeOrig,
                    remainingAmount = remBase,
                    remainingOriginalAmount = remOrig,
                    remainingBaseAmount = remBase,
                    currencyCode = row.normalizedDebtCurrency,
                )
                left -= takeBase
            } else {
                val takeOrig = takePayment.setScale(4, RoundingMode.HALF_UP)
                val remOrig = (row.remainingOriginalAmount - takeOrig)
                    .max(BigDecimal.ZERO)
                    .setScale(4, RoundingMode.HALF_UP)
                val fullRow = takePayment.compareTo(pca) >= 0
                val takeBase: BigDecimal? = if (fullRow) row.remainingBaseAmount else null
                val remBase: BigDecimal? = if (fullRow) BigDecimal.ZERO.setScale(1) else null
                lines += SettlementPreviewLine(
                    expenseId = row.expenseId,
                    amount = takeOrig,
                    baseAmount = takeBase,
                    originalAmount = takeOrig,
                    remainingAmount = remOrig,
                    remainingOriginalAmount = remOrig,
                    remainingBaseAmount = remBase,
                    currencyCode = row.normalizedDebtCurrency,
                )
                left -= takeOrig
            }
        }

        if (left > residualEpsilon) {
            return LocalRepaymentPreviewResult.Rejected(
                LocalRepaymentPreviewResult.Reason.EXCEEDS_CAP,
                "转账金额不能超过当前债务",
            )
        }

        return LocalRepaymentPreviewResult.Ready(
            SettlementPreview(
                activityId = snapshot.activityId,
                fromParticipantId = snapshot.fromParticipantId,
                toParticipantId = snapshot.toParticipantId,
                currency = cur,
                requestedAmount = amount,
                allocationMode = allocationMode,
                financialVersion = expectedVersion ?: 0L,
                targetExpenseIds = targetExpenseIds,
                lines = lines,
            ),
        )
    }

    private val debtRowComparator = Comparator<RepaymentDebtRow> { a, b ->
        val timeCmp = compareOccurredAt(a.occurredAt, b.occurredAt)
        if (timeCmp != 0) return@Comparator timeCmp
        val orderCmp = a.serverOrder.compareTo(b.serverOrder)
        if (orderCmp != 0) return@Comparator orderCmp
        a.expenseId.lowercase().compareTo(b.expenseId.lowercase())
    }

    private fun compareOccurredAt(a: String?, b: String?): Int {
        if (a == null && b == null) return 0
        if (a == null) return -1
        if (b == null) return 1
        val instantA = runCatching { Instant.parse(a.trim()) }.getOrNull()
        val instantB = runCatching { Instant.parse(b.trim()) }.getOrNull()
        if (instantA != null && instantB != null) {
            return instantA.compareTo(instantB)
        }
        return a.compareTo(b)
    }
}
