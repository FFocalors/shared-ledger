package com.ffocalors.sharedledger.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthUserSnapshotStoreTest {
    @Test
    fun inMemorySnapshotStoreWritesReadsAndClearsUser() {
        val store = InMemoryAuthUserSnapshotStore()
        assertNull(store.read())

        val user = AuthUser(
            id = "user-1",
            email = "test@example.com",
            displayName = "测试账号",
            avatarStyle = "sage",
        )
        store.write(user)
        assertEquals(user, store.read())

        store.clear()
        assertNull(store.read())
    }
}
