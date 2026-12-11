package com.ffocalors.sharedledger.ui.cache

import android.content.Context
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
import com.ffocalors.sharedledger.data.activity.ParticipantAvatarSummary
import com.ffocalors.sharedledger.data.expense.ExpenseIconKey
import com.ffocalors.sharedledger.ui.components.ActivityCardUiModel
import com.ffocalors.sharedledger.ui.components.ActivityKind
import com.ffocalors.sharedledger.ui.components.ActivityStatus
import com.ffocalors.sharedledger.ui.components.ExpenseCardUiModel
import com.ffocalors.sharedledger.ui.components.ParticipantUiModel
import com.ffocalors.sharedledger.ui.expense.ExpenseListUiState
import com.ffocalors.sharedledger.ui.theme.AvatarBackground
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class SnapshotEntry<T>(
    val value: T,
    val storedAtMillis: Long,
)

/**
 * 按用户隔离的本地只读查询快照存储。
 * 用于在进程被系统回收重建后快速恢复首页列表、活动详情及账单列表，避免首帧白屏/闪烁。
 */
interface QuerySnapshotStore {
    fun readHome(userId: String): SnapshotEntry<List<ActivityCardUiModel>>?
    fun writeHome(userId: String, cards: List<ActivityCardUiModel>, storedAtMillis: Long)
    fun removeHome(userId: String)

    fun readActivityDetail(userId: String, activityId: String): SnapshotEntry<ActivityDetail>?
    fun writeActivityDetail(userId: String, activityId: String, detail: ActivityDetail, storedAtMillis: Long)
    fun removeActivityDetail(userId: String, activityId: String)

    fun readExpenseList(
        userId: String,
        scopeKey: String,
        currencyCode: String,
        activityId: String = "",
    ): SnapshotEntry<ExpenseListUiState>?

    fun writeExpenseList(
        userId: String,
        scopeKey: String,
        currencyCode: String,
        state: ExpenseListUiState,
        storedAtMillis: Long,
        activityId: String = "",
    )

    fun removeExpenseScope(userId: String, activityId: String)

    fun clearUser(userId: String)
}

/** 仅用于 JVM 单元测试的内存快照实现。 */
class InMemoryQuerySnapshotStore : QuerySnapshotStore {
    private val lock = Any()
    private val homes = mutableMapOf<String, SnapshotEntry<List<ActivityCardUiModel>>>()
    private val details = mutableMapOf<Pair<String, String>, SnapshotEntry<ActivityDetail>>()
    private val expenses = mutableMapOf<ExpenseKey, SnapshotEntry<ExpenseListUiState>>()

    private data class ExpenseKey(
        val userId: String,
        val activityId: String,
        val scopeKey: String,
        val currencyCode: String,
    )

    override fun readHome(userId: String): SnapshotEntry<List<ActivityCardUiModel>>? =
        synchronized(lock) { homes[userId] }

    override fun writeHome(userId: String, cards: List<ActivityCardUiModel>, storedAtMillis: Long) {
        synchronized(lock) { homes[userId] = SnapshotEntry(cards, storedAtMillis) }
    }

    override fun removeHome(userId: String) {
        synchronized(lock) { homes.remove(userId) }
    }

    override fun readActivityDetail(userId: String, activityId: String): SnapshotEntry<ActivityDetail>? =
        synchronized(lock) { details[userId to activityId] }

    override fun writeActivityDetail(
        userId: String,
        activityId: String,
        detail: ActivityDetail,
        storedAtMillis: Long,
    ) {
        synchronized(lock) { details[userId to activityId] = SnapshotEntry(detail, storedAtMillis) }
    }

    override fun removeActivityDetail(userId: String, activityId: String) {
        synchronized(lock) { details.remove(userId to activityId) }
    }

    override fun readExpenseList(
        userId: String,
        scopeKey: String,
        currencyCode: String,
        activityId: String,
    ): SnapshotEntry<ExpenseListUiState>? = synchronized(lock) {
        expenses[ExpenseKey(userId, activityId, scopeKey, currencyCode)]
    }

    override fun writeExpenseList(
        userId: String,
        scopeKey: String,
        currencyCode: String,
        state: ExpenseListUiState,
        storedAtMillis: Long,
        activityId: String,
    ) {
        synchronized(lock) {
            expenses[ExpenseKey(userId, activityId, scopeKey, currencyCode)] = SnapshotEntry(state, storedAtMillis)
        }
    }

    override fun removeExpenseScope(userId: String, activityId: String) {
        synchronized(lock) {
            val keysToRemove = expenses.keys.filter {
                it.userId == userId && (it.activityId == activityId || it.scopeKey.startsWith("activity:$activityId"))
            }
            keysToRemove.forEach { expenses.remove(it) }
        }
    }

    override fun clearUser(userId: String) {
        synchronized(lock) {
            homes.remove(userId)
            details.keys.filter { it.first == userId }.forEach { details.remove(it) }
            expenses.keys.filter { it.userId == userId }.forEach { expenses.remove(it) }
        }
    }
}

class DiskQuerySnapshotStore(
    private val rootDir: File,
    private val maxDetailEntries: Int = MAX_DETAIL_ENTRIES,
    private val maxExpenseEntries: Int = MAX_EXPENSE_ENTRIES,
) : QuerySnapshotStore {
    constructor(context: Context) : this(
        File(context.applicationContext.cacheDir, SNAPSHOT_ROOT_DIR),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()

    override fun readHome(userId: String): SnapshotEntry<List<ActivityCardUiModel>>? {
        if (userId.isBlank()) return null
        val file = homeFile(userId)
        val envelope = readEnvelope<HomeSnapshotEnvelope>(file) ?: return null
        return SnapshotEntry(envelope.cards.map { it.toModel() }, envelope.storedAtMillis)
    }

    override fun writeHome(userId: String, cards: List<ActivityCardUiModel>, storedAtMillis: Long) {
        if (userId.isBlank()) return
        val envelope = HomeSnapshotEnvelope(
            storedAtMillis = storedAtMillis,
            cards = cards.map { it.toSnapshot() },
        )
        writeEnvelope(homeFile(userId), envelope)
    }

    override fun removeHome(userId: String) {
        if (userId.isBlank()) return
        synchronized(lock) { runCatching { homeFile(userId).delete() } }
    }

    override fun readActivityDetail(userId: String, activityId: String): SnapshotEntry<ActivityDetail>? {
        if (userId.isBlank() || activityId.isBlank()) return null
        val file = detailFile(userId, activityId)
        val envelope = readEnvelope<ActivityDetailSnapshotEnvelope>(file) ?: return null
        return SnapshotEntry(envelope.detail.toModel(), envelope.storedAtMillis)
    }

    override fun writeActivityDetail(
        userId: String,
        activityId: String,
        detail: ActivityDetail,
        storedAtMillis: Long,
    ) {
        if (userId.isBlank() || activityId.isBlank()) return
        val file = detailFile(userId, activityId)
        val envelope = ActivityDetailSnapshotEnvelope(
            storedAtMillis = storedAtMillis,
            detail = detail.toSnapshot(),
        )
        writeEnvelope(file, envelope)
        pruneOldest(detailDir(userId), maxDetailEntries)
    }

    override fun removeActivityDetail(userId: String, activityId: String) {
        if (userId.isBlank() || activityId.isBlank()) return
        synchronized(lock) { runCatching { detailFile(userId, activityId).delete() } }
    }

    override fun readExpenseList(
        userId: String,
        scopeKey: String,
        currencyCode: String,
        activityId: String,
    ): SnapshotEntry<ExpenseListUiState>? {
        if (userId.isBlank() || scopeKey.isBlank()) return null
        val file = expenseFile(userId, activityId, scopeKey, currencyCode)
        val envelope = readEnvelope<ExpenseListSnapshotEnvelope>(file) ?: return null
        return SnapshotEntry(envelope.state.toModel(), envelope.storedAtMillis)
    }

    override fun writeExpenseList(
        userId: String,
        scopeKey: String,
        currencyCode: String,
        state: ExpenseListUiState,
        storedAtMillis: Long,
        activityId: String,
    ) {
        if (userId.isBlank() || scopeKey.isBlank()) return
        val file = expenseFile(userId, activityId, scopeKey, currencyCode)
        val envelope = ExpenseListSnapshotEnvelope(
            storedAtMillis = storedAtMillis,
            state = state.toSnapshot(),
        )
        writeEnvelope(file, envelope)
        pruneOldest(expenseDir(userId), maxExpenseEntries)
    }

    override fun removeExpenseScope(userId: String, activityId: String) {
        if (userId.isBlank() || activityId.isBlank()) return
        val prefix = expenseActivityPrefix(activityId)
        synchronized(lock) {
            expenseDir(userId).listFiles()
                ?.filter { it.isFile && it.name.startsWith(prefix) }
                ?.forEach { runCatching { it.delete() } }
        }
    }

    override fun clearUser(userId: String) {
        if (userId.isBlank()) return
        synchronized(lock) {
            runCatching { userDir(userId).deleteRecursively() }
        }
    }

    private inline fun <reified T> readEnvelope(file: File): T? = synchronized(lock) {
        if (!file.isFile) return null
        return runCatching {
            json.decodeFromString<T>(file.readText(Charsets.UTF_8))
        }.getOrElse {
            runCatching { file.delete() }
            null
        }
    }

    private inline fun <reified T> writeEnvelope(target: File, value: T) {
        val payload = runCatching { json.encodeToString(value) }.getOrNull() ?: return
        synchronized(lock) {
            runCatching {
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeText(payload, Charsets.UTF_8)
                try {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: Throwable) {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            }
        }
    }

    private fun pruneOldest(dir: File, maxEntries: Int) {
        synchronized(lock) {
            val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") } ?: return
            if (files.size <= maxEntries) return
            files.sortedBy { it.lastModified() }
                .take(files.size - maxEntries)
                .forEach { runCatching { it.delete() } }
        }
    }

    private fun userDir(userId: String): File = File(rootDir, sha256Hex(userId))
    private fun homeFile(userId: String): File = File(userDir(userId), "home.json")
    private fun detailDir(userId: String): File = File(userDir(userId), "details")
    private fun detailFile(userId: String, activityId: String): File =
        File(detailDir(userId), "${sha256Hex(activityId)}.json")
    private fun expenseDir(userId: String): File = File(userDir(userId), "expenses")
    private fun expenseActivityPrefix(activityId: String): String =
        if (activityId.isBlank()) "exp_none_" else "exp_${sha256Hex(activityId)}_"
    private fun expenseFile(
        userId: String,
        activityId: String,
        scopeKey: String,
        currencyCode: String,
    ): File = File(
        expenseDir(userId),
        "${expenseActivityPrefix(activityId)}${sha256Hex("$scopeKey:$currencyCode")}.json",
    )

    companion object {
        private const val SNAPSHOT_ROOT_DIR = "query_snapshots"
        const val MAX_DETAIL_ENTRIES = 20
        const val MAX_EXPENSE_ENTRIES = 20
    }
}

private fun sha256Hex(raw: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte -> "%02x".format(byte) }
}

@Serializable
private data class HomeSnapshotEnvelope(
    val storedAtMillis: Long,
    val cards: List<ActivityCardSnapshotDto>,
)

@Serializable
private data class ActivityDetailSnapshotEnvelope(
    val storedAtMillis: Long,
    val detail: ActivityDetailSnapshotDto,
)

@Serializable
private data class ExpenseListSnapshotEnvelope(
    val storedAtMillis: Long,
    val state: ExpenseListSnapshotDto,
)

@Serializable
private data class AvatarBackgroundSnapshotDto(
    val isBound: Boolean,
    val presetId: String? = null,
    val stableKey: String? = null,
) {
    fun toModel(): AvatarBackground = if (isBound) {
        AvatarBackground.Bound(presetId, stableKey)
    } else {
        AvatarBackground.Unbound(stableKey.orEmpty())
    }
}

private fun AvatarBackground.toSnapshot(): AvatarBackgroundSnapshotDto = when (this) {
    is AvatarBackground.Bound -> AvatarBackgroundSnapshotDto(true, presetId, stableKey)
    is AvatarBackground.Unbound -> AvatarBackgroundSnapshotDto(false, null, stableKey)
}

@Serializable
private data class ParticipantUiSnapshotDto(
    val name: String,
    val avatarBackground: AvatarBackgroundSnapshotDto,
) {
    fun toModel(): ParticipantUiModel = ParticipantUiModel(name, avatarBackground.toModel())
}

private fun ParticipantUiModel.toSnapshot(): ParticipantUiSnapshotDto =
    ParticipantUiSnapshotDto(name, avatarBackground.toSnapshot())

@Serializable
private data class ActivityCardSnapshotDto(
    val name: String,
    val kind: String,
    val participantCount: Int,
    val status: String,
    val totalAmount: String? = null,
    val currencyCode: String = "CNY",
    val updatedAt: String,
    val participants: List<ParticipantUiSnapshotDto> = emptyList(),
    val activityId: String = "",
    val amountAvailable: Boolean = true,
) {
    fun toModel(): ActivityCardUiModel = ActivityCardUiModel(
        name = name,
        kind = runCatching { ActivityKind.valueOf(kind) }.getOrDefault(ActivityKind.Standard),
        participantCount = participantCount,
        status = runCatching { ActivityStatus.valueOf(status) }.getOrDefault(ActivityStatus.InProgress),
        totalAmount = totalAmount?.toBigDecimalOrNull(),
        currencyCode = currencyCode,
        updatedAt = updatedAt,
        participants = participants.map { it.toModel() },
        activityId = activityId,
        amountAvailable = amountAvailable,
    )
}

private fun ActivityCardUiModel.toSnapshot(): ActivityCardSnapshotDto = ActivityCardSnapshotDto(
    name = name,
    kind = kind.name,
    participantCount = participantCount,
    status = status.name,
    totalAmount = totalAmount?.toPlainString(),
    currencyCode = currencyCode,
    updatedAt = updatedAt,
    participants = participants.map { it.toSnapshot() },
    activityId = activityId,
    amountAvailable = amountAvailable,
)

@Serializable
private data class ActivityCurrencyBalanceSnapshotDto(
    val currency: String,
    val balance: String,
) {
    fun toModel() = ActivityCurrencyBalance(currency, balance)
}

@Serializable
private data class ParticipantAvatarSummarySnapshotDto(
    val participantId: String,
    val name: String,
    val claimedUserId: String? = null,
    val avatarStyle: String? = null,
) {
    fun toModel() = ParticipantAvatarSummary(participantId, name, claimedUserId, avatarStyle)
}

@Serializable
private data class ActivitySummarySnapshotDto(
    val id: String,
    val name: String,
    val type: String,
    val joinCode: String,
    val baseCurrency: String,
    val multiCurrencyEnabled: Boolean,
    val createdBy: String,
    val archivedAt: String? = null,
    val participantCount: Int,
    val participantNames: List<String> = emptyList(),
    val participantAvatars: List<ParticipantAvatarSummarySnapshotDto> = emptyList(),
    val status: String,
    val totalDebt: String,
    val totalPrepayment: String,
    val financialVersion: Long = 0,
    val participantsLockedAt: String? = null,
    val prepaymentBalancesByCurrency: List<ActivityCurrencyBalanceSnapshotDto>? = null,
    val hasUnsettledDebt: Boolean = false,
) {
    fun toModel() = ActivitySummary(
        id = id,
        name = name,
        type = runCatching { ActivityType.valueOf(type) }.getOrDefault(ActivityType.Normal),
        joinCode = joinCode,
        baseCurrency = baseCurrency,
        multiCurrencyEnabled = multiCurrencyEnabled,
        createdBy = createdBy,
        archivedAt = archivedAt,
        participantCount = participantCount,
        participantNames = participantNames,
        participantAvatars = participantAvatars.map { it.toModel() },
        status = runCatching { ActivityFinancialStatus.valueOf(status) }.getOrDefault(ActivityFinancialStatus.Active),
        totalDebt = totalDebt,
        totalPrepayment = totalPrepayment,
        financialVersion = financialVersion,
        participantsLockedAt = participantsLockedAt,
        prepaymentBalancesByCurrency = prepaymentBalancesByCurrency?.map { it.toModel() },
        hasUnsettledDebt = hasUnsettledDebt,
    )
}

private fun ActivitySummary.toSnapshot() = ActivitySummarySnapshotDto(
    id = id,
    name = name,
    type = type.name,
    joinCode = joinCode,
    baseCurrency = baseCurrency,
    multiCurrencyEnabled = multiCurrencyEnabled,
    createdBy = createdBy,
    archivedAt = archivedAt,
    participantCount = participantCount,
    participantNames = participantNames,
    participantAvatars = participantAvatars.map {
        ParticipantAvatarSummarySnapshotDto(it.participantId, it.name, it.claimedUserId, it.avatarStyle)
    },
    status = status.name,
    totalDebt = totalDebt,
    totalPrepayment = totalPrepayment,
    financialVersion = financialVersion,
    participantsLockedAt = participantsLockedAt,
    prepaymentBalancesByCurrency = prepaymentBalancesByCurrency?.map {
        ActivityCurrencyBalanceSnapshotDto(it.currency, it.balance)
    },
    hasUnsettledDebt = hasUnsettledDebt,
)

@Serializable
private data class ActivityMemberSnapshotDto(
    val id: String,
    val userId: String,
    val displayName: String,
    val isCreator: Boolean,
    val claimedParticipantId: String? = null,
    val avatarStyle: String? = null,
) {
    fun toModel() = ActivityMember(id, userId, displayName, isCreator, claimedParticipantId, avatarStyle)
}

@Serializable
private data class ParticipantSnapshotDto(
    val id: String,
    val activityId: String,
    val name: String,
    val order: Int,
    val claimedUserId: String? = null,
    val claimedUserName: String? = null,
    val avatarStyle: String? = null,
) {
    fun toModel() = Participant(id, activityId, name, order, claimedUserId, claimedUserName, avatarStyle)
}

@Serializable
private data class LedgerUnitSnapshotDto(
    val id: String,
    val activityId: String,
    val name: String,
    val type: String,
    val createdAt: String? = null,
    val isDeleted: Boolean = false,
    val deletedAt: String? = null,
    val deletedBy: String? = null,
    val participantScopeIds: Set<String>? = null,
    val participantScopeConfigured: Boolean = false,
) {
    fun toModel() = LedgerUnit(
        id = id,
        activityId = activityId,
        name = name,
        type = type,
        createdAt = createdAt,
        isDeleted = isDeleted,
        deletedAt = deletedAt,
        deletedBy = deletedBy,
        participantScopeIds = participantScopeIds,
        participantScopeConfigured = participantScopeConfigured,
    )
}

private fun LedgerUnit.toSnapshot() = LedgerUnitSnapshotDto(
    id = id,
    activityId = activityId,
    name = name,
    type = type,
    createdAt = createdAt,
    isDeleted = isDeleted,
    deletedAt = deletedAt,
    deletedBy = deletedBy,
    participantScopeIds = participantScopeIds,
    participantScopeConfigured = participantScopeConfigured,
)

@Serializable
private data class ActivityPermissionsSnapshotDto(
    val role: String,
    val canManageParticipants: Boolean,
    val canManageMembers: Boolean,
    val canEditSettings: Boolean,
    val canCreateSubActivity: Boolean,
    val canArchive: Boolean,
    val canDelete: Boolean,
) {
    fun toModel() = ActivityPermissions(
        role = runCatching { ActivityRole.valueOf(role) }.getOrDefault(ActivityRole.Member),
        canManageParticipants = canManageParticipants,
        canManageMembers = canManageMembers,
        canEditSettings = canEditSettings,
        canCreateSubActivity = canCreateSubActivity,
        canArchive = canArchive,
        canDelete = canDelete,
    )
}

@Serializable
private data class ActivityDetailSnapshotDto(
    val summary: ActivitySummarySnapshotDto,
    val members: List<ActivityMemberSnapshotDto>,
    val participants: List<ParticipantSnapshotDto>,
    val ledgerUnits: List<LedgerUnitSnapshotDto>,
    val currentUserRole: String,
    val permissions: ActivityPermissionsSnapshotDto,
    val deletedLedgerUnits: List<LedgerUnitSnapshotDto> = emptyList(),
) {
    fun toModel() = ActivityDetail(
        summary = summary.toModel(),
        members = members.map { it.toModel() },
        participants = participants.map { it.toModel() },
        ledgerUnits = ledgerUnits.map { it.toModel() },
        currentUserRole = runCatching { ActivityRole.valueOf(currentUserRole) }.getOrDefault(ActivityRole.Member),
        permissions = permissions.toModel(),
        deletedLedgerUnits = deletedLedgerUnits.map { it.toModel() },
    )
}

private fun ActivityDetail.toSnapshot() = ActivityDetailSnapshotDto(
    summary = summary.toSnapshot(),
    members = members.map {
        ActivityMemberSnapshotDto(it.id, it.userId, it.displayName, it.isCreator, it.claimedParticipantId, it.avatarStyle)
    },
    participants = participants.map {
        ParticipantSnapshotDto(it.id, it.activityId, it.name, it.order, it.claimedUserId, it.claimedUserName, it.avatarStyle)
    },
    ledgerUnits = ledgerUnits.map { it.toSnapshot() },
    currentUserRole = currentUserRole.name,
    permissions = ActivityPermissionsSnapshotDto(
        role = permissions.role.name,
        canManageParticipants = permissions.canManageParticipants,
        canManageMembers = permissions.canManageMembers,
        canEditSettings = permissions.canEditSettings,
        canCreateSubActivity = permissions.canCreateSubActivity,
        canArchive = permissions.canArchive,
        canDelete = permissions.canDelete,
    ),
    deletedLedgerUnits = deletedLedgerUnits.map { it.toSnapshot() },
)

@Serializable
private data class ExpenseCardSnapshotDto(
    val name: String,
    val amount: String,
    val currencyCode: String = "CNY",
    val payerName: String? = null,
    val participantCount: Int? = null,
    val time: String? = null,
    val participants: List<ParticipantUiSnapshotDto> = emptyList(),
    val expenseId: String = "",
    val amountAvailable: Boolean = true,
    val isDeleted: Boolean = false,
    val iconKey: String = ExpenseIconKey.MONEY,
    val financialLocked: Boolean = false,
) {
    fun toModel() = ExpenseCardUiModel(
        name = name,
        amount = amount.toBigDecimalOrNull() ?: BigDecimal.ZERO,
        currencyCode = currencyCode,
        payerName = payerName,
        participantCount = participantCount,
        time = time,
        participants = participants.map { it.toModel() },
        expenseId = expenseId,
        amountAvailable = amountAvailable,
        isDeleted = isDeleted,
        iconKey = iconKey,
        financialLocked = financialLocked,
    )
}

private fun ExpenseCardUiModel.toSnapshot() = ExpenseCardSnapshotDto(
    name = name,
    amount = amount.toPlainString(),
    currencyCode = currencyCode,
    payerName = payerName,
    participantCount = participantCount,
    time = time,
    participants = participants.map { it.toSnapshot() },
    expenseId = expenseId,
    amountAvailable = amountAvailable,
    isDeleted = isDeleted,
    iconKey = iconKey,
    financialLocked = financialLocked,
)

@Serializable
private data class ExpenseListSnapshotDto(
    val expenses: List<ExpenseCardSnapshotDto>,
    val totalBaseAmount: String,
    val participantBound: Boolean,
    val ledgerUnitTotals: Map<String, String>,
    val currencyCode: String,
) {
    fun toModel() = ExpenseListUiState(
        isLoading = false,
        isRefreshing = false,
        expenses = expenses.map { it.toModel() },
        totalBaseAmount = totalBaseAmount.toBigDecimalOrNull() ?: BigDecimal.ZERO,
        participantBound = participantBound,
        ledgerUnitTotals = ledgerUnitTotals.mapValues { (_, value) ->
            value.toBigDecimalOrNull() ?: BigDecimal.ZERO
        },
        currencyCode = currencyCode,
    )
}

private fun ExpenseListUiState.toSnapshot() = ExpenseListSnapshotDto(
    expenses = expenses.map { it.toSnapshot() },
    totalBaseAmount = totalBaseAmount.toPlainString(),
    participantBound = participantBound,
    ledgerUnitTotals = ledgerUnitTotals.mapValues { (_, value) -> value.toPlainString() },
    currencyCode = currencyCode,
)
