package com.ffocalors.sharedledger.ui.debug

import android.util.Log
import com.ffocalors.sharedledger.BuildConfig
import com.ffocalors.sharedledger.data.financial.FinancialReadResult
import com.ffocalors.sharedledger.data.financial.FinancialRecordRepository
import com.ffocalors.sharedledger.data.financial.PrepaymentInput
import com.ffocalors.sharedledger.data.financial.PrepaymentPreview
import com.ffocalors.sharedledger.data.transfer.PreviewSettlementInput
import com.ffocalors.sharedledger.data.transfer.SettlementPreview
import com.ffocalors.sharedledger.data.transfer.TransferRepository
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 纯函数比对本地与服务端还款试算结果。
 * 若两者版本不一致（并发期间账务被更新），视为正常并发推进，返回 null。
 */
internal fun diffRepaymentPreview(
    local: SettlementPreview,
    remote: SettlementPreview,
): String? {
    if (local.financialVersion != remote.financialVersion) return null
    if (local.lines.size != remote.lines.size) {
        return "repayment line count mismatch: local=${local.lines.size}, remote=${remote.lines.size} " +
            "(activity=${local.activityId}, amount=${local.requestedAmount.toPlainString()} ${local.currency}, v=${local.financialVersion})"
    }
    local.lines.forEachIndexed { index, localLine ->
        val remoteLine = remote.lines[index]
        if (localLine.expenseId != remoteLine.expenseId) {
            return "line[$index] expenseId mismatch: local=${localLine.expenseId}, remote=${remoteLine.expenseId}"
        }
        if (localLine.amount.compareTo(remoteLine.amount) != 0) {
            return "line[$index](${localLine.expenseId}) amount mismatch: local=${localLine.amount}, remote=${remoteLine.amount}"
        }
        if (!decimalMatchesIfPresent(localLine.remainingOriginalAmount, remoteLine.remainingOriginalAmount)) {
            return "line[$index](${localLine.expenseId}) remainingOriginal mismatch: local=${localLine.remainingOriginalAmount}, remote=${remoteLine.remainingOriginalAmount}"
        }
        if (!decimalMatchesIfPresent(localLine.remainingBaseAmount, remoteLine.remainingBaseAmount)) {
            return "line[$index](${localLine.expenseId}) remainingBase mismatch: local=${localLine.remainingBaseAmount}, remote=${remoteLine.remainingBaseAmount}"
        }
    }
    return null
}

/**
 * 纯函数比对本地与服务端预存冲抵试算结果。
 */
internal fun diffPrepaymentPreview(
    local: PrepaymentPreview,
    remote: PrepaymentPreview,
): String? {
    if (local.financialVersion != null &&
        remote.financialVersion != null &&
        local.financialVersion != remote.financialVersion
    ) {
        return null
    }
    if (local.settlementAmount.compareTo(remote.settlementAmount) != 0) {
        return "prepayment settlementAmount mismatch: local=${local.settlementAmount}, remote=${remote.settlementAmount} (activity=${local.activityId})"
    }
    if (local.newPrepaymentBalance.compareTo(remote.newPrepaymentBalance) != 0) {
        return "prepayment newBalance mismatch: local=${local.newPrepaymentBalance}, remote=${remote.newPrepaymentBalance} (activity=${local.activityId})"
    }
    return null
}

private fun decimalMatchesIfPresent(local: BigDecimal?, remote: BigDecimal?): Boolean {
    if (local == null) return true
    if (remote == null) return false
    return local.compareTo(remote) == 0
}

/**
 * 仅在 Debug 构建启用的后台影子对账器：
 * 延迟 800ms 后抽样调用服务端预览接口并比对结果，不一致时记录警告日志；Release 下完全空操作。
 */
class LocalPreviewParityChecker(
    private val enabled: Boolean = BuildConfig.DEBUG,
    private val delayMillis: Long = 800L,
    private val logger: (String) -> Unit = { message -> Log.w("LocalPreviewParity", message) },
) {
    private var repaymentJob: Job? = null
    private var prepaymentJob: Job? = null

    fun checkRepayment(
        scope: CoroutineScope,
        repository: TransferRepository,
        input: PreviewSettlementInput,
        localPreview: SettlementPreview,
    ) {
        if (!enabled) return
        repaymentJob?.cancel()
        repaymentJob = scope.launch {
            delay(delayMillis)
            try {
                val remote = repository.previewSettlement(input).getOrNull() ?: return@launch
                diffRepaymentPreview(localPreview, remote)?.let(logger)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // 影子对账静默吞掉网络等异常，绝不影响主流程
            }
        }
    }

    fun checkPrepayment(
        scope: CoroutineScope,
        repository: FinancialRecordRepository,
        input: PrepaymentInput,
        localPreview: PrepaymentPreview,
    ) {
        if (!enabled) return
        prepaymentJob?.cancel()
        prepaymentJob = scope.launch {
            delay(delayMillis)
            try {
                val result = repository.previewPrepayment(input)
                if (result is FinancialReadResult.Success) {
                    diffPrepaymentPreview(localPreview, result.value)?.let(logger)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // 影子对账静默吞掉网络等异常，绝不影响主流程
            }
        }
    }
}
