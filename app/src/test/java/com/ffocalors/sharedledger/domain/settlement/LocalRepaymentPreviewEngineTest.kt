package com.ffocalors.sharedledger.domain.settlement

import com.ffocalors.sharedledger.data.transfer.SettlementAllocationMode
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRepaymentPreviewEngineTest {

    @Test
    fun fifoAllocatesAcrossMultipleExpensesByOccurredAtThenOrder() {
        val snapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 5L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("100.0")),
            debts = listOf(
                debt("exp-late", "CNY", "60.0000", "60.0", "2026-09-20T12:00:00Z", version = 5L, order = 2),
                debt("exp-same-2", "CNY", "30.0000", "30.0", "2026-09-19T10:00:00Z", version = 5L, order = 1),
                debt("exp-same-1", "CNY", "20.0000", "20.0", "2026-09-19T10:00:00Z", version = 5L, order = 0),
            ),
        )

        val result = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("45.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        )

        assertTrue(result is LocalRepaymentPreviewResult.Ready)
        val preview = (result as LocalRepaymentPreviewResult.Ready).preview
        assertEquals(2, preview.lines.size)

        assertEquals("exp-same-1", preview.lines[0].expenseId)
        assertEquals(0, BigDecimal("20.0").compareTo(preview.lines[0].amount))
        assertEquals(0, BigDecimal.ZERO.compareTo(preview.lines[0].remainingBaseAmount!!))
        assertEquals(0, BigDecimal.ZERO.compareTo(preview.lines[0].remainingOriginalAmount!!))

        assertEquals("exp-same-2", preview.lines[1].expenseId)
        assertEquals(0, BigDecimal("25.0").compareTo(preview.lines[1].amount))
        assertEquals(0, BigDecimal("5.0").compareTo(preview.lines[1].remainingBaseAmount!!))
        assertEquals(0, BigDecimal("5.0").compareTo(preview.lines[1].remainingOriginalAmount!!))
    }

    @Test
    fun targetedModeOnlyAllocatesSelectedSubset() {
        val snapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 3L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("90.0")),
            debts = listOf(
                debt("exp-1", "CNY", "30.0000", "30.0", "2026-09-18T10:00:00Z", version = 3L, order = 0),
                debt("exp-2", "CNY", "40.0000", "40.0", "2026-09-19T10:00:00Z", version = 3L, order = 1),
                debt("exp-3", "CNY", "20.0000", "20.0", "2026-09-20T10:00:00Z", version = 3L, order = 2),
            ),
        )

        val result = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("50.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.TARGETED,
            targetExpenseIds = listOf("exp-2", "exp-3"),
        )

        assertTrue(result is LocalRepaymentPreviewResult.Ready)
        val lines = (result as LocalRepaymentPreviewResult.Ready).preview.lines
        assertEquals(listOf("exp-2", "exp-3"), lines.map { it.expenseId })
        assertEquals(0, BigDecimal("40.0").compareTo(lines[0].amount))
        assertEquals(0, BigDecimal("10.0").compareTo(lines[1].amount))
        assertEquals(0, BigDecimal("10.0").compareTo(lines[1].remainingBaseAmount!!))
    }

    @Test
    fun rejectsBaseCurrencyWithTwoDecimalPlaces() {
        val snapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 1L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("50.0")),
            debts = listOf(debt("exp-1", "CNY", "50.0000", "50.0", "2026-09-18T10:00:00Z", version = 1L)),
        )

        val result = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("10.25"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        )

        assertTrue(result is LocalRepaymentPreviewResult.Rejected)
        assertEquals(
            LocalRepaymentPreviewResult.Reason.BASE_CURRENCY_SCALE,
            (result as LocalRepaymentPreviewResult.Rejected).reason,
        )
    }

    @Test
    fun rejectsAmountExceedingPairOrSelectedCap() {
        val snapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 2L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("100.0")),
            debts = listOf(
                debt("exp-1", "CNY", "40.0000", "40.0", "2026-09-18T10:00:00Z", version = 2L, order = 0),
                debt("exp-2", "CNY", "60.0000", "60.0", "2026-09-19T10:00:00Z", version = 2L, order = 1),
            ),
        )

        val exceedPair = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("100.1"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        )
        assertEquals(
            LocalRepaymentPreviewResult.Reason.EXCEEDS_CAP,
            (exceedPair as LocalRepaymentPreviewResult.Rejected).reason,
        )

        val exceedSelected = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("45.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.TARGETED,
            targetExpenseIds = listOf("exp-1"),
        )
        assertEquals(
            LocalRepaymentPreviewResult.Reason.EXCEEDS_CAP,
            (exceedSelected as LocalRepaymentPreviewResult.Rejected).reason,
        )
    }

    @Test
    fun foreignCurrencyPaymentMatchesOnlySameCurrencyWithFourDecimals() {
        val snapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 4L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("172.0"), "USD" to BigDecimal("10.0000")),
            debts = listOf(
                debt("exp-cny", "CNY", "100.0000", "100.0", "2026-09-18T10:00:00Z", version = 4L, order = 0),
                debt("exp-usd", "USD", "10.0000", "72.0", "2026-09-19T10:00:00Z", version = 4L, order = 1),
            ),
        )

        val result = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("3.1234"),
            currency = "USD",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        )

        assertTrue(result is LocalRepaymentPreviewResult.Ready)
        val lines = (result as LocalRepaymentPreviewResult.Ready).preview.lines
        assertEquals(1, lines.size)
        assertEquals("exp-usd", lines[0].expenseId)
        assertEquals(0, BigDecimal("3.1234").compareTo(lines[0].amount))
        assertEquals(0, BigDecimal("6.8766").compareTo(lines[0].remainingOriginalAmount!!))
        assertNull(lines[0].remainingBaseAmount)
    }

    @Test
    fun basePaymentOnForeignDebtHandlesPartialAndFullSettlement() {
        val snapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 6L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("72.0"), "USD" to BigDecimal("10.0000")),
            debts = listOf(
                debt("exp-usd", "USD", "10.0000", "72.0", "2026-09-19T10:00:00Z", version = 6L),
            ),
        )

        val partial = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("30.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        ) as LocalRepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal("30.0").compareTo(partial.preview.lines[0].amount))
        assertEquals(0, BigDecimal("42.0").compareTo(partial.preview.lines[0].remainingBaseAmount!!))
        assertNull(partial.preview.lines[0].remainingOriginalAmount)

        val full = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("72.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        ) as LocalRepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal("72.0").compareTo(full.preview.lines[0].amount))
        assertEquals(0, BigDecimal.ZERO.compareTo(full.preview.lines[0].remainingBaseAmount!!))
        assertEquals(0, BigDecimal.ZERO.compareTo(full.preview.lines[0].remainingOriginalAmount!!))
    }

    @Test
    fun subOneDecimalForeignDebtExcludedFromBaseButPayableInOriginalCurrency() {
        val snapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 7L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("10.0"), "JPY" to BigDecimal("0.0100")),
            debts = listOf(
                debt("exp-jpy-tiny", "JPY", "0.0100", "0.0", "2026-09-18T10:00:00Z", version = 7L, order = 0),
                debt("exp-cny", "CNY", "10.0000", "10.0", "2026-09-19T10:00:00Z", version = 7L, order = 1),
            ),
        )

        val basePay = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("10.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        ) as LocalRepaymentPreviewResult.Ready
        assertEquals(listOf("exp-cny"), basePay.preview.lines.map { it.expenseId })

        val jpyPay = LocalRepaymentPreviewEngine.preview(
            snapshot = snapshot,
            amount = BigDecimal("0.01"),
            currency = "JPY",
            allocationMode = SettlementAllocationMode.TARGETED,
            targetExpenseIds = listOf("exp-jpy-tiny"),
        ) as LocalRepaymentPreviewResult.Ready
        assertEquals(listOf("exp-jpy-tiny"), jpyPay.preview.lines.map { it.expenseId })
        assertEquals(0, BigDecimal.ZERO.compareTo(jpyPay.preview.lines[0].remainingOriginalAmount!!))
    }

    @Test
    fun rejectsIneligibleTargetAndStaleSnapshot() {
        val baseSnapshot = RepaymentSnapshot(
            activityId = "act-1",
            baseCurrency = "CNY",
            financialVersion = 5L,
            fromParticipantId = "debtor",
            toParticipantId = "creditor",
            capByCurrency = mapOf("CNY" to BigDecimal("50.0")),
            debts = listOf(
                debt("exp-1", "CNY", "50.0000", "50.0", "2026-09-18T10:00:00Z", version = 5L),
            ),
        )
        val ineligible = LocalRepaymentPreviewEngine.preview(
            snapshot = baseSnapshot,
            amount = BigDecimal("10.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.TARGETED,
            targetExpenseIds = listOf("exp-missing"),
        )
        assertEquals(
            LocalRepaymentPreviewResult.Reason.INELIGIBLE_TARGET,
            (ineligible as LocalRepaymentPreviewResult.Rejected).reason,
        )

        val staleSnapshot = baseSnapshot.copy(
            debts = listOf(debt("exp-1", "CNY", "50.0000", "50.0", "2026-09-18T10:00:00Z", version = 4L)),
        )
        val stale = LocalRepaymentPreviewEngine.preview(
            snapshot = staleSnapshot,
            amount = BigDecimal("10.0"),
            currency = "CNY",
            allocationMode = SettlementAllocationMode.FIFO,
            targetExpenseIds = emptyList(),
        )
        assertEquals(
            LocalRepaymentPreviewResult.Reason.STALE_SNAPSHOT,
            (stale as LocalRepaymentPreviewResult.Rejected).reason,
        )
    }

    private fun debt(
        expenseId: String,
        currency: String,
        original: String,
        base: String,
        occurredAt: String,
        version: Long? = 1L,
        order: Int = 0,
    ) = RepaymentDebtRow(
        expenseId = expenseId,
        debtorParticipantId = "debtor",
        creditorParticipantId = "creditor",
        debtCurrency = currency,
        remainingOriginalAmount = BigDecimal(original),
        remainingBaseAmount = BigDecimal(base),
        occurredAt = occurredAt,
        financialVersion = version,
        serverOrder = order,
    )
}
