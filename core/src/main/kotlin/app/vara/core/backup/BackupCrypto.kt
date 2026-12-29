package app.vara.core.backup

import java.io.DataInputStream
import java.io.EOFException
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password encryption for backup files, as a stream so large backups never sit in memory.
 *
 * File layout: magic `VARAENC1`, iterations (int), salt (16 bytes), nonce prefix (7 bytes),
 * then chunks. Each chunk is up to [CHUNK] bytes of data sealed with AES-256-GCM. The nonce
 * is the prefix, a 4-byte chunk counter and a final-chunk flag, so chunks can't be reordered,
 * dropped or cut off without the read failing. The header is bound to every chunk.
 * The key comes from the password with PBKDF2-HMAC-SHA256.
 */
object BackupCrypto {
    val MAGIC = "VARAENC1".toByteArray(Charsets.US_ASCII)
    const val CHUNK = 64 * 1024
    private const val TAG_BYTES = 16
    private const val SALT_BYTES = 16
    private const val PREFIX_BYTES = 7
    const val DEFAULT_ITERATIONS = 210_000

    fun isEncrypted(head: ByteArray): Boolean = head.size >= MAGIC.size && head.copyOf(MAGIC.size).contentEquals(MAGIC)

    fun encrypt(out: OutputStream, password: CharArray, iterations: Int = DEFAULT_ITERATIONS): OutputStream {
        require(password.isNotEmpty()) { "Password is empty" }
        val rnd = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(rnd::nextBytes)
        val prefix = ByteArray(PREFIX_BYTES).also(rnd::nextBytes)
        val header = ByteBuffer.allocate(MAGIC.size + 4 + SALT_BYTES + PREFIX_BYTES)
            .put(MAGIC).putInt(iterations).put(salt).put(prefix).array()
        out.write(header)
        return SealingStream(out, deriveKey(password, salt, iterations), prefix, header)
    }

    /** Reads the header and returns a stream of the decrypted data. Throws [WrongPasswordException] on a bad password. */
    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val din = DataInputStream(input)
        val magic = ByteArray(MAGIC.size).also { din.readFully(it) }
        if (!magic.contentEquals(MAGIC)) throw IOException("Not an encrypted Notary backup")
        val iterations = din.readInt()
        if (iterations !in 10_000..10_000_000) throw IOException("Damaged backup header")
        val salt = ByteArray(SALT_BYTES).also { din.readFully(it) }
        val prefix = ByteArray(PREFIX_BYTES).also { din.readFully(it) }
        val header = ByteBuffer.allocate(MAGIC.size + 4 + SALT_BYTES + PREFIX_BYTES)
            .put(MAGIC).putInt(iterations).put(salt).put(prefix).array()
        return OpeningStream(din, deriveKey(password, salt, iterations), prefix, header)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun nonce(prefix: ByteArray, counter: Int, last: Boolean): ByteArray =
        ByteBuffer.allocate(12).put(prefix).putInt(counter).put(if (last) 1 else 0).array()

    private class SealingStream(
        out: OutputStream,
        private val key: SecretKeySpec,
        private val prefix: ByteArray,
        private val header: ByteArray,
    ) : FilterOutputStream(out) {
        private val buf = ByteArray(CHUNK)
        private var len = 0
        private var counter = 0
        private var closed = false

        override fun write(b: Int) {
            if (len == CHUNK) seal(last = false)
            buf[len++] = b.toByte()
        }

        override fun write(b: ByteArray, off: Int, n: Int) {
            var o = off
            var left = n
            while (left > 0) {
                if (len == CHUNK) seal(last = false)
                val take = minOf(left, CHUNK - len)
                System.arraycopy(b, o, buf, len, take)
                len += take; o += take; left -= take
            }
        }

        private fun seal(last: Boolean) {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, nonce(prefix, counter, last)))
            c.updateAAD(header)
            out.write(c.doFinal(buf, 0, len))
            counter++
            len = 0
        }

        override fun flush() = out.flush()

        override fun close() {
            if (closed) return
            closed = true
            seal(last = true)
            out.flush()
            out.close()
        }
    }

    private class OpeningStream(
        private val input: DataInputStream,
        private val key: SecretKeySpec,
        private val prefix: ByteArray,
        private val header: ByteArray,
    ) : InputStream() {
        private val sealedSize = CHUNK + TAG_BYTES
        private var current = ByteArray(0)
        private var pos = 0
        private var counter = 0
        private var done = false
        private var pending: ByteArray? = null

        private fun readSealed(): ByteArray? {
            val b = ByteArray(sealedSize)
            var n = 0
            while (n < sealedSize) {
                val r = input.read(b, n, sealedSize - n)
                if (r < 0) break
                n += r
            }
            return if (n == 0) null else b.copyOf(n)
        }

        private fun fill(): Boolean {
            if (done) return false
            val chunk = pending ?: readSealed() ?: throw EOFException("Backup file is cut off")
            pending = null
            // A chunk is the last one when nothing follows it.
            val next = if (chunk.size == sealedSize) readSealed() else null
            val last = next == null
            pending = next
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, nonce(prefix, counter, last)))
            c.updateAAD(header)
            current = try {
                c.doFinal(chunk)
            } catch (e: AEADBadTagException) {
                if (counter == 0) throw WrongPasswordException() else throw IOException("Backup file is damaged", e)
            }
            pos = 0
            counter++
            if (last) done = true
            return true
        }

        override fun read(): Int {
            while (pos >= current.size) if (!fill()) return -1
            return current[pos++].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= current.size) if (!fill()) return -1
            val n = minOf(len, current.size - pos)
            System.arraycopy(current, pos, b, off, n)
            pos += n
            return n
        }

        override fun close() = input.close()
    }
}

class WrongPasswordException : IOException("Wrong password, or the file is not this backup")
