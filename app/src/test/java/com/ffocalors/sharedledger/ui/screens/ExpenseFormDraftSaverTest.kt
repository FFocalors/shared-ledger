package com.ffocalors.sharedledger.ui.screens

import com.ffocalors.sharedledger.data.expense.ExpenseIconKey
import com.ffocalors.sharedledger.data.expense.ExpenseSplitMethod
import com.ffocalors.sharedledger.ui.expense.ExpenseFormDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpenseFormDraftSaverTest {
    @Test
    fun encodesAndDecodesAllDraftFieldsLosslessly() {
        val original = ExpenseFormDraft(
            ledgerUnitId = "ledger-1",
            originalExpenseId = "exp-orig",
            title = "居酒屋晚餐",
            amount = "12800.50",
            currency = "JPY",
            fxRate = "0.048",
            payerIds = listOf("p1", "p2"),
            payerAmounts = mapOf("p1" to "8000", "p2" to "4800.50"),
            splitMethod = ExpenseSplitMethod.Manual,
            manualSplitAmounts = mapOf("p1" to "6000.25", "p2" to "6800.25"),
            aaParticipantIds = listOf("p1", "p2", "p3"),
            occurredAt = "2026-12-11T08:00:00Z",
            note = "含酒水",
            iconKey = ExpenseIconKey.DINING,
            expenseVersion = 7L,
        )

        val encoded = encodeExpenseFormDraft(original)
        val decoded = decodeExpenseFormDraft(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun invalidJsonReturnsNullSafely() {
        assertNull(decodeExpenseFormDraft("broken-json"))
    }
}
