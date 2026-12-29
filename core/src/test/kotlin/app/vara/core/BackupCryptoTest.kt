package app.vara.core

import app.vara.core.backup.BackupCrypto
import app.vara.core.backup.WrongPasswordException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

class BackupCryptoTest {
    private val pw = "correct horse".toCharArray()

    private fun seal(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        BackupCrypto.encrypt(bos, pw, iterations = 10_000).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun open(sealed: ByteArray, password: CharArray = pw) =
        BackupCrypto.decrypt(ByteArrayInputStream(sealed), password).use { it.readBytes() }

    @Test fun roundTripsAllSizes() {
        val c = BackupCrypto.CHUNK
        for (size in listOf(0, 1, c - 1, c, c + 1, 3 * c + 5)) {
            val data = Random(size).nextBytes(size)
            val sealed = seal(data)
            assertTrue(BackupCrypto.isEncrypted(sealed))
            assertArrayEquals("size $size", data, open(sealed))
        }
    }

    @Test fun wrongPasswordIsReported() {
        val sealed = seal("secret diary".toByteArray())
        try {
            open(sealed, "wrong".toCharArray())
            fail()
        } catch (_: WrongPasswordException) {
        }
    }

    @Test fun tamperingIsDetected() {
        val data = Random(1).nextBytes(BackupCrypto.CHUNK * 2 + 10)
        val sealed = seal(data)
        sealed[sealed.size - 30] = (sealed[sealed.size - 30].toInt() xor 1).toByte()
        try {
            open(sealed)
            fail()
        } catch (_: IOException) {
        }
    }

    @Test fun cuttingOffTheEndIsDetected() {
        val data = Random(2).nextBytes(BackupCrypto.CHUNK * 3)
        val sealed = seal(data)
        // Drop the whole last chunk: the one before it was not sealed as the last one.
        val cut = sealed.copyOf(sealed.size - (BackupCrypto.CHUNK + 16))
        try {
            open(cut)
            fail()
        } catch (_: IOException) {
        }
    }
}
