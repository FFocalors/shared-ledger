package com.ffocalors.sharedledger.domain.settlement

import com.ffocalors.sharedledger.data.financial.FinancialContext
import com.ffocalors.sharedledger.data.financial.PrepaymentPreview
import java.math.BigDecimal
import java.math.RoundingMode

sealed interface LocalPrepaymentPreviewResult {
    data class Ready(val preview: PrepaymentPreview) : LocalPrepaymentPreviewResult
    data class Rejected(val message: String) : LocalPrepaymentPreviewResult
}

/**
 * 本地预存冲抵试算引擎：复刻服务端 `public.preview_prepayment` 逻辑。
 * 自动计算本次预存优先冲抵双边债务的金额及冲抵后剩余转入预存账户的新余额。
 */
object LocalPrepaymentPreviewEngine {
    fun preview(
        context: FinancialContext,
        ownerParticipantId: String,
        custodianParticipantId: String,
        amount: BigDecimal,
        currency: String,
        requestId: String? = null,
    ): LocalPrepaymentPreviewResult {
        val base = context.baseCurrency.trim().uppercase()
        val cur = currency.trim().uppercase().ifBlank { base }

        if (ownerParticipantId.isBlank() ||
            custodianParticipantId.isBlank() ||
            ownerParticipantId == custodianParticipantId
        ) {
            return LocalPrepaymentPreviewResult.Rejected("预存所有者和保管人不能是同一位参与人")
        }
        if (amount <= BigDecimal.ZERO) {
            return LocalPrepaymentPreviewResult.Rejected("请输入大于 0 的金额")
        }
        if (cur == base && amount.compareTo(amount.setScale(1, RoundingMode.HALF_UP)) != 0) {
            return LocalPrepaymentPreviewResult.Rejected("基准币种金额最多保留 1 位小数")
        }

        val cap = context.bilateralDebts
            .asSequence()
            .filter { debt ->
                debt.debtorParticipantId == ownerParticipantId &&
                    debt.creditorParticipantId == custodianParticipantId &&
                    (cur == base || debt.currency.trim().equals(cur, ignoreCase = true))
            }
            .fold(BigDecimal.ZERO) { acc, debt ->
                acc + if (cur == base) debt.baseAmount else debt.originalAmount
            }
            .max(BigDecimal.ZERO)

        val currentBalance = context.accounts
            .firstOrNull { account ->
                account.owner.participantId == ownerParticipantId &&
                    account.custodian.participantId == custodianParticipantId &&
                    account.currency.trim().equals(cur, ignoreCase = true)
            }
            ?.balance ?: BigDecimal.ZERO

        val settlementAmount = minOf(amount, cap)
        val prepaymentAmount = (amount - cap).max(BigDecimal.ZERO)
        val newBalance = currentBalance + prepaymentAmount

        return LocalPrepaymentPreviewResult.Ready(
            PrepaymentPreview(
                activityId = context.activityId,
                ownerParticipantId = ownerParticipantId,
                custodianParticipantId = custodianParticipantId,
                currency = cur,
                requestedAmount = amount,
                settlementAmount = settlementAmount,
                newPrepaymentBalance = newBalance,
                financialVersion = context.financialVersion,
                requestId = requestId,
            ),
        )
    }
}
