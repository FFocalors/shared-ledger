package com.ffocalors.sharedledger.ui.attachment

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 暂存新建/编辑账单尚未上传的本地附件字节与元数据。
 * 在切后台导致进程被系统回收重建时用于无感恢复待上传图片；
 * 主动返回出栈或上传完成后应清理对应草稿。
 */
interface AttachmentDraftStore {
    fun readDrafts(draftKey: String): List<AttachmentClientItem>
    fun saveDraftItem(draftKey: String, item: AttachmentClientItem)
    fun removeDraftItem(draftKey: String, clientId: String)
    fun clearDraft(draftKey: String)
    fun cleanupStaleDrafts(
        maxAgeMillis: Long = STALE_DRAFT_MAX_AGE_MILLIS,
        nowMillis: Long = System.currentTimeMillis(),
    )

    companion object {
        const val STALE_DRAFT_MAX_AGE_MILLIS = 24 * 60 * 60_000L
    }
}

class InMemoryAttachmentDraftStore : AttachmentDraftStore {
    private val lock = Any()
    private val store = mutableMapOf<String, MutableMap<String, AttachmentClientItem>>()

    override fun readDrafts(draftKey: String): List<AttachmentClientItem> = synchronized(lock) {
        store[draftKey]?.values?.toList().orEmpty()
    }

    override fun saveDraftItem(draftKey: String, item: AttachmentClientItem) {
        synchronized(lock) {
            store.getOrPut(draftKey) { linkedMapOf() }[item.clientId] = item
        }
    }

    override fun removeDraftItem(draftKey: String, clientId: String) {
        synchronized(lock) {
            store[draftKey]?.remove(clientId)
        }
    }

    override fun clearDraft(draftKey: String) {
        synchronized(lock) {
            store.remove(draftKey)
        }
    }

    override fun cleanupStaleDrafts(maxAgeMillis: Long, nowMillis: Long) = Unit
}

class DiskAttachmentDraftStore(
    private val rootDir: File,
) : AttachmentDraftStore {
    constructor(context: Context) : this(
        File(context.applicationContext.cacheDir, DRAFT_DIRECTORY),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()

    override fun readDrafts(draftKey: String): List<AttachmentClientItem> {
        val dir = safeDraftDir(draftKey) ?: return emptyList()
        return synchronized(lock) {
            if (!dir.isDirectory) return@synchronized emptyList()
            val metaFiles = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }
                ?.sortedBy { it.lastModified() }
                ?: return@synchronized emptyList()
            metaFiles.mapNotNull { metaFile ->
                runCatching {
                    val meta = json.decodeFromString<DraftAttachmentMetaDto>(metaFile.readText(Charsets.UTF_8))
                    val safeClientId = sanitizeSegment(meta.clientId) ?: return@runCatching null
                    val bytesFile = File(dir, "$safeClientId.bin")
                    if (!bytesFile.isFile) return@runCatching null
                    val bytes = bytesFile.readBytes()
                    AttachmentClientItem(
                        clientId = meta.clientId,
                        scope = AttachmentScope(
                            activityId = meta.activityId,
                            ledgerUnitId = meta.ledgerUnitId,
                            expenseId = meta.expenseId,
                            kind = runCatching { AttachmentScopeKind.valueOf(meta.scopeKind) }
                                .getOrDefault(AttachmentScopeKind.Expense),
                        ),
                        fileName = meta.fileName,
                        mimeType = meta.mimeType,
                        sizeBytes = meta.sizeBytes,
                        status = AttachmentClientStatus.Pending,
                        bytes = bytes,
                    )
                }.getOrNull()
            }
        }
    }

    override fun saveDraftItem(draftKey: String, item: AttachmentClientItem) {
        val bytes = item.bytes ?: return
        val dir = safeDraftDir(draftKey) ?: return
        val safeClientId = sanitizeSegment(item.clientId) ?: return
        val meta = DraftAttachmentMetaDto(
            clientId = item.clientId,
            activityId = item.scope.activityId,
            ledgerUnitId = item.scope.ledgerUnitId,
            expenseId = item.scope.expenseId,
            scopeKind = item.scope.kind.name,
            fileName = item.fileName,
            mimeType = item.mimeType,
            sizeBytes = item.sizeBytes,
        )
        val encoded = runCatching { json.encodeToString(meta) }.getOrNull() ?: return
        synchronized(lock) {
            runCatching {
                dir.mkdirs()
                File(dir, "$safeClientId.bin").writeBytes(bytes)
                File(dir, "$safeClientId.json").writeText(encoded, Charsets.UTF_8)
            }
        }
    }

    override fun removeDraftItem(draftKey: String, clientId: String) {
        val dir = safeDraftDir(draftKey) ?: return
        val safeClientId = sanitizeSegment(clientId) ?: return
        synchronized(lock) {
            runCatching {
                File(dir, "$safeClientId.bin").delete()
                File(dir, "$safeClientId.json").delete()
            }
        }
    }

    override fun clearDraft(draftKey: String) {
        val dir = safeDraftDir(draftKey) ?: return
        synchronized(lock) {
            runCatching { dir.deleteRecursively() }
        }
    }

    override fun cleanupStaleDrafts(maxAgeMillis: Long, nowMillis: Long) {
        val cutoff = nowMillis - maxAgeMillis
        synchronized(lock) {
            rootDir.listFiles()?.filter { it.isDirectory && it.lastModified() < cutoff }?.forEach {
                runCatching { it.deleteRecursively() }
            }
        }
    }

    private fun safeDraftDir(draftKey: String): File? {
        val safe = sanitizeSegment(draftKey) ?: return null
        return File(rootDir, safe)
    }

    private fun sanitizeSegment(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        val sanitized = trimmed.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return sanitized.takeUnless { it == "." || it == ".." || it.isBlank() }
    }

    private companion object {
        const val DRAFT_DIRECTORY = "attachment-drafts"
    }
}

@Serializable
private data class DraftAttachmentMetaDto(
    val clientId: String,
    val activityId: String,
    val ledgerUnitId: String,
    val expenseId: String? = null,
    val scopeKind: String = AttachmentScopeKind.Expense.name,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
)
