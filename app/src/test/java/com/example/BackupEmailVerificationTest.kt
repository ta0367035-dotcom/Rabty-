package com.example

import com.example.util.BackupEmailVerification
import org.junit.Assert.*
import org.junit.Test

class BackupEmailVerificationTest {
    @Test fun validEmail() {
        assertTrue(BackupEmailVerification.isValidEmail("a@b.com"))
        assertFalse(BackupEmailVerification.isValidEmail("not-an-email"))
    }
    @Test fun codeVerifiesOnlyBeforeExpiry() {
        val hash = BackupEmailVerification.hashCode("a@b.com", "123456")
        assertTrue(BackupEmailVerification.verify("a@b.com", "123456", hash, 2000, 1000))
        assertFalse(BackupEmailVerification.verify("a@b.com", "000000", hash, 2000, 1000))
        assertFalse(BackupEmailVerification.verify("a@b.com", "123456", hash, 2000, 3000))
    }
}
