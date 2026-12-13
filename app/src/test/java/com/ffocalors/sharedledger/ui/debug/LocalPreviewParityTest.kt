package com.ffocalors.sharedledger.ui.debug

import com.ffocalors.sharedledger.data.financial.PrepaymentPreview
import com.ffocalors.sharedledger.data.transfer.SettlementAllocationMode
import com.ffocalors.sharedledger.data.transfer.SettlementPreview
import com.ffocalors.sharedledger.data.transfer.SettlementPreviewLine
import java.math.BigDecimal
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPreviewParityTest {
    @Test
    fun matchingRepaymentPreviewsReturnNullDiff() {
        val local = SettlementPreview(
            activityId = "act-1",
            fromParticipantId = "from",
            toParticipantId = "to",
            currency = "CNY",
            requestedAmount = BigDecimal("30.0"),
            allocationMode = SettlementAllocationMode.FIFO,
            financialVersion = 4L,
            lines = listOf(
                SettlementPreviewLine(
                    expenseId = "exp-1",
                    amount = BigDecimal("30.0"),
                    remainingOriginalAmount = null,
                    remainingBaseAmount = BigDecimal("10.0"),
                ),
            ),
        )
        val remote = local.copy(
            lines = listOf(
                SettlementPreviewLine(
                    expenseId = "exp-1",
                    amount = BigDecimal("30.0000"),
                    remainingOriginalAmount = BigDecimal("1.3900"),
                    remainingBaseAmount = BigDecimal("10.0"),
                ),
            ),
        )

        assertNull(diffRepaymentPreview(local, remote))
    }

    @Test
    fun mismatchedRepaymentAmountReturnsDiffAndVersionDriftIsIgnored() {
        val local = SettlementPreview(
            activityId = "act-1",
            fromParticipantId = "from",
            toParticipantId = "to",
            currency = "CNY",
            requestedAmount = BigDecimal("30.0"),
            allocationMode = SettlementAllocationMode.FIFO,
            financialVersion = 4L,
            lines = listOf(SettlementPreviewLine(expenseId = "exp-1", amount = BigDecimal("30.0"))),
        )
        val remoteMismatch = local.copy(
            lines = listOf(SettlementPreviewLine(expenseId = "exp-1", amount = BigDecimal("29.0"))),
        )
        val diff = diffRepaymentPreview(local, remoteMismatch)
        assertNotNull(diff)
        assertTrue(diff!!.contains("amount mismatch"))

        val remoteNewerVersion = remoteMismatch.copy(financialVersion = 5L)
        assertNull(diffRepaymentPreview(local, remoteNewerVersion))
    }

    @Test
    fun prepaymentParityChecksAmountsWhenVersionMatches() {
        val local = PrepaymentPreview(
            activityId = "act-1",
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            currency = "CNY",
            requestedAmount = BigDecimal("100.0"),
            settlementAmount = BigDecimal("40.0"),
            newPrepaymentBalance = BigDecimal("60.0"),
            financialVersion = 3L,
        )
        assertNull(diffPrepaymentPreview(local, local.copy()))
        assertNotNull(diffPrepaymentPreview(local, local.copy(settlementAmount = BigDecimal("30.0"))))
        assertNull(diffPrepaymentPreview(local, local.copy(settlementAmount = BigDecimal("30.0"), financialVersion = 4L)))
    }
}
