package com.ffocalors.sharedledger.data.auth

import android.content.Context

/**
 * 同步读写当前登录用户快照的边界接口。
 * 首帧启动时可据此直接恢复已认证状态，避免等待异步会话初始化而卸载导航栈。
 */
interface AuthUserSnapshotStore {
    fun read(): AuthUser?
    fun write(user: AuthUser)
    fun clear()
}

/** 仅用于 JVM 单元测试的内存快照实现。 */
class InMemoryAuthUserSnapshotStore(
    initialUser: AuthUser? = null,
) : AuthUserSnapshotStore {
    private var cached: AuthUser? = initialUser

    override fun read(): AuthUser? = cached

    override fun write(user: AuthUser) {
        cached = user
    }

    override fun clear() {
        cached = null
    }
}

/** 基于 SharedPreferences 的轻量级同步用户快照持久化实现。 */
class PreferencesAuthUserSnapshotStore(context: Context) : AuthUserSnapshotStore {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    override fun read(): AuthUser? {
        val id = prefs.getString(KEY_ID, null)?.takeIf(String::isNotBlank) ?: return null
        val email = prefs.getString(KEY_EMAIL, null).orEmpty()
        val displayName = prefs.getString(KEY_DISPLAY_NAME, null)?.takeIf(String::isNotBlank)
            ?: email
        val avatarStyle = prefs.getString(KEY_AVATAR_STYLE, null)
        return AuthUser(
            id = id,
            email = email,
            displayName = displayName,
            avatarStyle = avatarStyle,
        )
    }

    override fun write(user: AuthUser) {
        prefs.edit()
            .putString(KEY_ID, user.id)
            .putString(KEY_EMAIL, user.email)
            .putString(KEY_DISPLAY_NAME, user.displayName)
            .putString(KEY_AVATAR_STYLE, user.avatarStyle)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val PREFS_NAME = "shared_ledger_auth_snapshot"
        const val KEY_ID = "user_id"
        const val KEY_EMAIL = "email"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_AVATAR_STYLE = "avatar_style"
    }
}
