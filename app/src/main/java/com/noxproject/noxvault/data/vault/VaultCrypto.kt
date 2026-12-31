package com.noxproject.noxvault.data.vault

import android.media.MediaDataSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.io.RandomAccessFile
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Vault file format ("NXV1"): 4-byte magic + 8-byte random nonce prefix, then independent AES-256-GCM
 * chunks of 256 KiB (+16-byte tag). The nonce is prefix + chunk index; the top bit of the index marks the
 * final chunk, so truncation and reordering are detected. Chunking allows streaming big videos and seeking.
 */
object VaultCrypto {
    const val CHUNK = 256 * 1024
    const val TAG = 16
    const val HEADER = 12
    private val MAGIC = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'V'.code.toByte(), 1)
    private val rng = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { rng.nextBytes(it) }

    fun sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")

    fun deriveKey(secret: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // ------------------------------------------------------------------ small blobs (index, wrapped keys)

    /** nonce(12) + AES-GCM ciphertext. */
    fun sealBlob(key: ByteArray, plain: ByteArray): ByteArray {
        val nonce = randomBytes(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return nonce + c.doFinal(plain)
    }

    fun openBlob(key: ByteArray, blob: ByteArray): ByteArray {
        if (blob.size < 12 + TAG) throw IOException("blob too short")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, blob, 0, 12))
        return c.doFinal(blob, 12, blob.size - 12)
    }

    // ------------------------------------------------------------------ chunked files

    private fun nonce(prefix: ByteArray, index: Int, last: Boolean): ByteArray {
        val n = ByteArray(12)
        System.arraycopy(prefix, 0, n, 0, 8)
        val idx = if (last) index or Int.MIN_VALUE else index
        n[8] = (idx ushr 24).toByte()
        n[9] = (idx ushr 16).toByte()
        n[10] = (idx ushr 8).toByte()
        n[11] = idx.toByte()
        return n
    }

    private fun chunkCipher(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray): Cipher {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(aad)
        return c
    }

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    /** Writes encrypted chunks one by one. */
    class ChunkEncryptor(private val key: ByteArray, private val out: OutputStream) {
        private val prefix = randomBytes(8)
        private val header = MAGIC + prefix
        private var index = 0

        init { out.write(header) }

        fun writeChunk(buf: ByteArray, len: Int, last: Boolean) {
            val c = chunkCipher(Cipher.ENCRYPT_MODE, key, nonce(prefix, index, last), header)
            out.write(c.doFinal(buf, 0, len))
            index++
        }
    }

    /** Encrypts [input] into [output]; returns the SHA-256 of the plaintext. */
    fun encrypt(key: ByteArray, input: InputStream, output: OutputStream): ByteArray {
        val enc = ChunkEncryptor(key, output)
        val md = sha256()
        val pin = PushbackInputStream(input, 1)
        val buf = ByteArray(CHUNK)
        while (true) {
            val n = readFully(pin, buf)
            var last = n < CHUNK
            if (!last) {
                val b = pin.read()
                if (b == -1) last = true else pin.unread(b)
            }
            md.update(buf, 0, n)
            enc.writeChunk(buf, n, last)
            if (last) break
        }
        return md.digest()
    }

    fun encryptBytes(key: ByteArray, plain: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(plain.size + 64)
        encrypt(key, ByteArrayInputStream(plain), bos)
        return bos.toByteArray()
    }

    /** Sequentially decrypts; [sink] gets (plain chunk, length, isLast). */
    fun decryptChunks(key: ByteArray, input: InputStream, sink: (ByteArray, Int, Boolean) -> Unit) {
        val header = ByteArray(HEADER)
        if (readFully(input, header) != HEADER) throw IOException("not a vault file")
        for (i in MAGIC.indices) if (header[i] != MAGIC[i]) throw IOException("not a vault file")
        val prefix = header.copyOfRange(4, 12)
        val pin = PushbackInputStream(input, 1)
        val buf = ByteArray(CHUNK + TAG)
        var index = 0
        while (true) {
            val n = readFully(pin, buf)
            if (n < TAG) throw IOException("truncated")
            var last = n < buf.size
            if (!last) {
                val b = pin.read()
                if (b == -1) last = true else pin.unread(b)
            }
            val plain = chunkCipher(Cipher.DECRYPT_MODE, key, nonce(prefix, index, last), header).doFinal(buf, 0, n)
            sink(plain, plain.size, last)
            if (last) break
            index++
        }
    }

    /** Decrypts into [output]; returns the SHA-256 of the plaintext. */
    fun decrypt(key: ByteArray, input: InputStream, output: OutputStream?): ByteArray {
        val md = sha256()
        decryptChunks(key, input) { b, n, _ ->
            md.update(b, 0, n)
            output?.write(b, 0, n)
        }
        return md.digest()
    }

    fun decryptBytes(key: ByteArray, enc: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(enc.size)
        decrypt(key, ByteArrayInputStream(enc), bos)
        return bos.toByteArray()
    }

    /** Decrypts with [oldKey] and encrypts with [newKey] chunk by chunk (no plaintext ever touches disk). */
    fun reencrypt(oldKey: ByteArray, input: InputStream, newKey: ByteArray, output: OutputStream) {
        val enc = ChunkEncryptor(newKey, output)
        decryptChunks(oldKey, input) { b, n, last -> enc.writeChunk(b, n, last) }
    }
}

/** Random-access reader over an encrypted vault file (used for photos and video playback). */
class VaultFileReader(file: File, private val key: ByteArray) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val header = ByteArray(VaultCrypto.HEADER)
    private val prefix: ByteArray
    private val chunkCount: Int
    private val lastCipherLen: Long
    val plainSize: Long

    private var cacheIndex = -1
    private var cache = ByteArray(0)

    init {
        raf.readFully(header)
        val magic = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'V'.code.toByte(), 1)
        for (i in magic.indices) if (header[i] != magic[i]) throw IOException("not a vault file")
        prefix = header.copyOfRange(4, 12)
        val body = raf.length() - VaultCrypto.HEADER
        if (body < VaultCrypto.TAG) throw IOException("truncated")
        val stride = (VaultCrypto.CHUNK + VaultCrypto.TAG).toLong()
        chunkCount = ((body + stride - 1) / stride).toInt()
        lastCipherLen = body - (chunkCount - 1) * stride
        plainSize = (chunkCount - 1).toLong() * VaultCrypto.CHUNK + (lastCipherLen - VaultCrypto.TAG)
    }

    private fun nonce(index: Int, last: Boolean): ByteArray {
        val n = ByteArray(12)
        System.arraycopy(prefix, 0, n, 0, 8)
        val idx = if (last) index or Int.MIN_VALUE else index
        n[8] = (idx ushr 24).toByte()
        n[9] = (idx ushr 16).toByte()
        n[10] = (idx ushr 8).toByte()
        n[11] = idx.toByte()
        return n
    }

    private fun load(idx: Int): ByteArray {
        if (idx == cacheIndex) return cache
        val last = idx == chunkCount - 1
        val stride = (VaultCrypto.CHUNK + VaultCrypto.TAG).toLong()
        val len = if (last) lastCipherLen.toInt() else stride.toInt()
        raf.seek(VaultCrypto.HEADER + idx * stride)
        val buf = ByteArray(len)
        raf.readFully(buf)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(idx, last)))
        c.updateAAD(header)
        cache = c.doFinal(buf)
        cacheIndex = idx
        return cache
    }

    @Synchronized
    fun readAt(position: Long, dst: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (position >= plainSize) return -1
        var read = 0
        var p = position
        while (read < len && p < plainSize) {
            val chunk = load((p / VaultCrypto.CHUNK).toInt())
            val inChunk = (p % VaultCrypto.CHUNK).toInt()
            val n = minOf(len - read, chunk.size - inChunk)
            System.arraycopy(chunk, inChunk, dst, off + read, n)
            read += n
            p += n
        }
        return read
    }

    fun readAll(): ByteArray {
        val out = ByteArrayOutputStream(plainSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        var pos = 0L
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = readAt(pos, buf, 0, buf.size)
            if (n <= 0) break
            out.write(buf, 0, n)
            pos += n
        }
        return out.toByteArray()
    }

    override fun close() {
        try { raf.close() } catch (_: Exception) { }
    }
}

/** Lets MediaPlayer play a video straight from the encrypted file, with seeking. */
class VaultMediaDataSource(private val reader: VaultFileReader) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
        reader.readAt(position, buffer, offset, size)

    override fun getSize(): Long = reader.plainSize

    override fun close() = reader.close()
}
