package com.ffocalors.sharedledger.domain.settlement

import com.ffocalors.sharedledger.data.financial.BilateralDebtSnapshot
import com.ffocalors.sharedledger.data.financial.FinancialContext
import com.ffocalors.sharedledger.data.financial.PrepaymentAccount
import com.ffocalors.sharedledger.domain.financial.ParticipantInfo
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPrepaymentPreviewEngineTest {
    private val owner = ParticipantInfo("owner", "付款方")
    private val custodian = ParticipantInfo("custodian", "保管人")

    @Test
    fun offsetsDebtFullyWhenAmountIsLessThanOrEqualToCap() {
        val context = contextWith(
            debts = listOf(BilateralDebtSnapshot("owner", "custodian", "CNY", BigDecimal("100.0"), BigDecimal("100.0"))),
            balance = BigDecimal("20.0"),
        )

        val less = LocalPrepaymentPreviewEngine.preview(
            context = context,
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            amount = BigDecimal("60.0"),
            currency = "CNY",
        ) as LocalPrepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal("60.0").compareTo(less.preview.settlementAmount))
        assertEquals(0, BigDecimal("20.0").compareTo(less.preview.newPrepaymentBalance))

        val equal = LocalPrepaymentPreviewEngine.preview(
            context = context,
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            amount = BigDecimal("100.0"),
            currency = "CNY",
        ) as LocalPrepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal("100.0").compareTo(equal.preview.settlementAmount))
        assertEquals(0, BigDecimal("20.0").compareTo(equal.preview.newPrepaymentBalance))
    }

    @Test
    fun addsOverflowToExistingOrZeroBalance() {
        val withExisting = contextWith(
            debts = listOf(BilateralDebtSnapshot("owner", "custodian", "CNY", BigDecimal("40.0"), BigDecimal("40.0"))),
            balance = BigDecimal("15.0"),
        )
        val overflow = LocalPrepaymentPreviewEngine.preview(
            context = withExisting,
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            amount = BigDecimal("100.0"),
            currency = "CNY",
        ) as LocalPrepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal("40.0").compareTo(overflow.preview.settlementAmount))
        assertEquals(0, BigDecimal("75.0").compareTo(overflow.preview.newPrepaymentBalance))
        assertEquals(9L, overflow.preview.financialVersion)

        val withoutAccount = contextWith(debts = emptyList(), balance = null)
        val fresh = LocalPrepaymentPreviewEngine.preview(
            context = withoutAccount,
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            amount = BigDecimal("50.0"),
            currency = "CNY",
        ) as LocalPrepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal.ZERO.compareTo(fresh.preview.settlementAmount))
        assertEquals(0, BigDecimal("50.0").compareTo(fresh.preview.newPrepaymentBalance))
    }

    @Test
    fun basePrepaymentAggregatesAllCurrenciesWhileForeignUsesOnlyMatchingCurrency() {
        val context = contextWith(
            debts = listOf(
                BilateralDebtSnapshot("owner", "custodian", "CNY", BigDecimal("50.0"), BigDecimal("50.0")),
                BilateralDebtSnapshot("owner", "custodian", "USD", BigDecimal("10.0000"), BigDecimal("72.0")),
            ),
            balance = BigDecimal("5.00"),
            accountCurrency = "USD",
        )

        val basePreview = LocalPrepaymentPreviewEngine.preview(
            context = context,
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            amount = BigDecimal("130.0"),
            currency = "CNY",
        ) as LocalPrepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal("122.0").compareTo(basePreview.preview.settlementAmount))
        assertEquals(0, BigDecimal("8.0").compareTo(basePreview.preview.newPrepaymentBalance))

        val usdPreview = LocalPrepaymentPreviewEngine.preview(
            context = context,
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            amount = BigDecimal("14.50"),
            currency = "USD",
        ) as LocalPrepaymentPreviewResult.Ready
        assertEquals(0, BigDecimal("10.0").compareTo(usdPreview.preview.settlementAmount))
        assertEquals(0, BigDecimal("9.5").compareTo(usdPreview.preview.newPrepaymentBalance))
    }

    @Test
    fun rejectsSamePartyAndInvalidBaseScale() {
        val context = contextWith(debts = emptyList(), balance = null)
        val sameParty = LocalPrepaymentPreviewEngine.preview(
            context = context,
            ownerParticipantId = "owner",
            custodianParticipantId = "owner",
            amount = BigDecimal("10.0"),
            currency = "CNY",
        )
        assertTrue(sameParty is LocalPrepaymentPreviewResult.Rejected)

        val badScale = LocalPrepaymentPreviewEngine.preview(
            context = context,
            ownerParticipantId = "owner",
            custodianParticipantId = "custodian",
            amount = BigDecimal("10.25"),
            currency = "CNY",
        )
        assertTrue(badScale is LocalPrepaymentPreviewResult.Rejected)
    }

    private fun contextWith(
        debts: List<BilateralDebtSnapshot>,
        balance: BigDecimal?,
        accountCurrency: String = "CNY",
    ) = FinancialContext(
        activityId = "act-1",
        currency = "CNY",
        participants = listOf(owner, custodian),
        currentParticipantId = "owner",
        accounts = listOfNotNull(
            balance?.let {
                PrepaymentAccount(
                    accountId = "acc-1",
                    owner = owner,
                    custodian = custodian,
                    balance = it,
                    currency = accountCurrency,
                )
            },
        ),
        baseCurrency = "CNY",
        multiCurrencyEnabled = true,
        financialVersion = 9L,
        bilateralDebts = debts,
    )
}
