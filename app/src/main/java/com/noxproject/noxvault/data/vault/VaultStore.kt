package com.noxproject.noxvault.data.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Base64
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.exifinterface.media.ExifInterface
import com.noxproject.noxvault.data.SecurePrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher

data class VaultItem(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val added: Long,
    val video: Boolean,
    val durationMs: Long,
    /** 0 = in the vault; otherwise the time it was moved to the recycle bin. */
    val deleted: Long = 0L
) {
    val isImage: Boolean get() = mime.startsWith("image/")
    val isDoc: Boolean get() = !video && !isImage

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("mime", mime).put("size", size)
        .put("added", added).put("video", video).put("dur", durationMs).put("del", deleted)

    companion object {
        fun fromJson(o: JSONObject) = VaultItem(
            o.getString("id"), o.optString("name", "item"), o.optString("mime", "application/octet-stream"),
            o.optLong("size"), o.optLong("added"), o.optBoolean("video"), o.optLong("dur"), o.optLong("del")
        )
    }
}

class WrongBackupPasswordException : Exception("Wrong backup password")

/**
 * Encrypted photo / video vault. Items live in app-private storage as chunked AES-256-GCM files; the
 * vault key (VMK) is random and is only ever stored wrapped (PIN + Keystore, and optionally fingerprint).
 * The recovery key, security question and the 10-tap device-lock fallback cannot unwrap it.
 */
class VaultStore private constructor(private val app: Context) {

    companion object {
        private const val PIN_ITER = 150_000
        private const val BACKUP_ITER = 300_000
        private val BACKUP_MAGIC = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'B'.code.toByte(), 2)
        private val UUID_RE = Regex("^[0-9a-fA-F-]{36}$")

        @Volatile private var instance: VaultStore? = null

        fun get(ctx: Context): VaultStore =
            instance ?: synchronized(this) {
                instance ?: VaultStore(ctx.applicationContext).also { instance = it }
            }

        private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
        private fun b64d(s: String) = Base64.decode(s, Base64.NO_WRAP)
    }

    private val dir = File(app.filesDir, "vault")
    private val itemsDir = File(dir, "items")
    private val keysFile = File(dir, "keys.json")
    private val indexFile = File(dir, "index.nxi")
    private val shareDir = File(app.cacheDir, "vault_share")

    private var vmk: ByteArray? = null

    var isOpen by mutableStateOf(false)
        private set
    var items by mutableStateOf<List<VaultItem>>(emptyList())
        private set

    /** Session-only switches. Both are ON by default and switch back on whenever the vault locks. */
    var screenshotBlock by mutableStateOf(true)
    var shareBlock by mutableStateOf(true)

    private var heldUntil = 0L

    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    init {
        shareDir.deleteRecursively()
    }

    // ------------------------------------------------------------------ state

    fun isSetUp(): Boolean = keysFile.exists()

    /** Every operation works on its own copy, so locking (which zeroes the master copy) can never corrupt a write in flight. */
    private fun requireKey(): ByteArray = vmk?.copyOf() ?: throw IOException("Vault is locked")

    /** True when the encrypted index could not be read: the vault is then read-only so nothing is overwritten. */
    var indexBroken by mutableStateOf(false)
        private set

    private fun requireWritable() {
        if (indexBroken) throw IOException("Vault index unreadable")
    }

    fun holdForExternal() {
        heldUntil = SystemClock.elapsedRealtime() + 120_000
    }

    fun releaseHold() {
        heldUntil = 0
    }

    /** Returns true if a trip to a picker/share sheet outlasted its allowance (the vault is then locked by the caller). */
    fun holdExpired(): Boolean = heldUntil != 0L && SystemClock.elapsedRealtime() > heldUntil

    /** Called when the app leaves the screen. Pickers launched from the vault keep it open for a short while. */
    fun onAppStopped(screenInteractive: Boolean) {
        if (!screenInteractive || SystemClock.elapsedRealtime() >= heldUntil) lock()
    }

    // Locking is never deferred: an interrupted operation must not be able to keep the vault open.
    fun beginOp() { }

    fun endOp() { }

    fun lock() {
        heldUntil = 0
        vmk?.fill(0)
        vmk = null
        isOpen = false
        items = emptyList()
        thumbs.evictAll()
        shareDir.deleteRecursively()
        screenshotBlock = true
        shareBlock = true
        indexBroken = false
    }

    // ------------------------------------------------------------------ keys

    private fun readKeys(): JSONObject? = try {
        if (keysFile.exists()) JSONObject(String(keysFile.readBytes())) else null
    } catch (e: Exception) { null }

    private fun writeAtomic(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        if (!tmp.renameTo(file)) throw IOException("Could not save ${file.name}")
    }

    private fun putPinWrap(keys: JSONObject, key: ByteArray, pin: String) {
        val salt = VaultCrypto.randomBytes(16)
        val inner = VaultCrypto.sealBlob(VaultCrypto.deriveKey(pin, salt, PIN_ITER), key)
        keys.put("salt", b64(salt)).put("iter", PIN_ITER).put("pin", b64(KeystoreBox.seal(inner)))
    }

    /** Creates the vault with a fresh random key wrapped by [pin]. */
    @Synchronized
    fun create(pin: String) {
        itemsDir.mkdirs()
        val key = VaultCrypto.randomBytes(32)
        val keys = JSONObject().put("v", 1)
        putPinWrap(keys, key, pin)
        writeAtomic(keysFile, keys.toString().toByteArray())
        vmk = key
        items = emptyList()
        saveIndex()
        isOpen = true
    }

    /** Returns the vault key, or null for a wrong PIN. Throws [KeystoreLostException] if the phone key is gone. */
    fun unwrapWithPin(pin: String): ByteArray? {
        val k = readKeys() ?: return null
        val outer = KeystoreBox.open(b64d(k.getString("pin")))
        val key = VaultCrypto.deriveKey(pin, b64d(k.getString("salt")), k.getInt("iter"))
        return try { VaultCrypto.openBlob(key, outer) } catch (e: Exception) { null }
    }

    @Synchronized
    fun open(key: ByteArray) {
        vmk = key.copyOf()
        indexBroken = false
        items = try { loadIndex() } catch (e: Exception) { indexBroken = true; emptyList() }
        isOpen = true
    }

    /** Re-wraps the vault key with the current app PIN (needs the vault to be open). */
    @Synchronized
    fun relinkPin(newPin: String) {
        val keys = readKeys() ?: return
        putPinWrap(keys, requireKey(), newPin)
        writeAtomic(keysFile, keys.toString().toByteArray())
    }

    /** App PIN changed from Settings, where the old PIN is known: re-wrap straight away, else flag it. */
    fun onPinChanged(oldPin: String, newPin: String, prefs: SecurePrefs) {
        if (!isSetUp()) return
        val key = try { unwrapWithPin(oldPin) } catch (e: Exception) { null }
        if (key == null) {
            prefs.vaultPinStale = true
            return
        }
        synchronized(this) {
            val keys = readKeys() ?: return
            putPinWrap(keys, key, newPin)
            writeAtomic(keysFile, keys.toString().toByteArray())
        }
        key.fill(0)
        prefs.vaultPinStale = false
    }

    // ---- fingerprint

    fun fingerprintLinked(): Boolean = readKeys()?.has("fp") == true

    fun fingerprintDecryptCipher(): Cipher? {
        val fp = readKeys()?.optJSONObject("fp") ?: return null
        return FingerprintKey.decryptCipher(b64d(fp.getString("iv")))
    }

    fun unwrapFingerprint(authorised: Cipher): ByteArray? = try {
        val fp = readKeys()?.optJSONObject("fp")
        if (fp == null) null else authorised.doFinal(b64d(fp.getString("ct")))
    } catch (e: Exception) { null }

    @Synchronized
    fun storeFingerprintWrap(authorised: Cipher) {
        val keys = readKeys() ?: return
        val ct = authorised.doFinal(requireKey())
        keys.put("fp", JSONObject().put("iv", b64(authorised.iv)).put("ct", b64(ct)))
        writeAtomic(keysFile, keys.toString().toByteArray())
    }

    @Synchronized
    fun removeFingerprint() {
        val keys = readKeys() ?: return
        keys.remove("fp")
        writeAtomic(keysFile, keys.toString().toByteArray())
        FingerprintKey.delete()
    }

    // ------------------------------------------------------------------ index

    private fun loadIndex(): List<VaultItem> {
        if (!indexFile.exists()) return emptyList()
        val json = String(VaultCrypto.openBlob(requireKey(), indexFile.readBytes()))
        val arr = JSONArray(json)
        return (0 until arr.length()).map { VaultItem.fromJson(arr.getJSONObject(it)) }
    }

    private fun saveIndex() {
        requireWritable()
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        writeAtomic(indexFile, VaultCrypto.sealBlob(requireKey(), arr.toString().toByteArray()))
    }

    private fun fileOf(id: String) = File(itemsDir, "$id.nxv")
    private fun thumbOf(id: String) = File(itemsDir, "$id.nxt")

    // ------------------------------------------------------------------ import

    private fun displayName(uri: Uri): String? = try {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) { null }

    /** Encrypts one file, verifies the encrypted copy by hashing it back, and adds it. Throws on any problem. */
    fun importOne(src: Uri): VaultItem {
        requireWritable()
        val key = requireKey()
        val cr = app.contentResolver
        val id = UUID.randomUUID().toString()
        itemsDir.mkdirs()
        val tmp = File(itemsDir, "$id.tmp")
        val dest = fileOf(id)
        try {
            val srcHash = (cr.openInputStream(src) ?: throw IOException("Cannot open file")).use { ins ->
                BufferedOutputStream(FileOutputStream(tmp)).use { bos -> VaultCrypto.encrypt(key, ins, bos) }
            }
            val checkHash = BufferedInputStream(FileInputStream(tmp)).use { VaultCrypto.decrypt(key, it, null) }
            if (!MessageDigest.isEqual(srcHash, checkHash)) throw IOException("Verification failed")
            if (!tmp.renameTo(dest)) throw IOException("Could not store file")
        } catch (e: Exception) {
            tmp.delete()
            dest.delete()
            throw e
        }

        val mime = cr.getType(src) ?: "application/octet-stream"
        val video = mime.startsWith("video/")
        var duration = 0L
        var thumb: ByteArray? = null
        try {
            if (video) {
                val r = videoThumb(src)
                thumb = r.first
                duration = r.second
            } else if (mime.startsWith("image/")) {
                thumb = imageThumb(src)
            }
        } catch (_: Exception) { }
        thumb?.let { t ->
            try { thumbOf(id).writeBytes(VaultCrypto.encryptBytes(key, t)) } catch (_: Exception) { }
        }

        val plainSize = VaultFileReader(dest, key).use { it.plainSize }
        val item = VaultItem(id, displayName(src) ?: "item", mime, plainSize, System.currentTimeMillis(), video, duration)
        synchronized(this) {
            items = items + item
            saveIndex()
        }
        return item
    }

    private fun exifDegrees(orientation: Int) = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }

    private fun toJpeg(bmp: Bitmap, maxSide: Int): ByteArray {
        val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } else bmp
        val bos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, bos)
        return bos.toByteArray()
    }

    private fun imageThumb(src: Uri): ByteArray? {
        val cr = app.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(src)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 480 && bounds.outHeight / (sample * 2) >= 480) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = cr.openInputStream(src)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val deg = try {
            cr.openInputStream(src)?.use {
                exifDegrees(ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
            } ?: 0f
        } catch (e: Exception) { 0f }
        val rotated = if (deg != 0f) {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
        } else bmp
        return toJpeg(rotated, 360)
    }

    private fun videoThumb(src: Uri): Pair<ByteArray?, Long> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(app, src)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frame = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: r.getFrameAtTime(0)
            return Pair(frame?.let { toJpeg(it, 360) }, dur)
        } finally {
            try { r.release() } catch (_: Exception) { }
        }
    }

    // ------------------------------------------------------------------ read / delete

    fun thumbnail(item: VaultItem): Bitmap? {
        thumbs.get(item.id)?.let { return it }
        val f = thumbOf(item.id)
        if (!f.exists()) return null
        return try {
            val bytes = VaultCrypto.decryptBytes(requireKey(), f.readBytes())
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { thumbs.put(item.id, it) }
        } catch (e: Exception) { null }
    }

    fun openReader(item: VaultItem): VaultFileReader = VaultFileReader(fileOf(item.id), requireKey())

    /** Decodes a photo for the viewer, scaled to fit [maxSide] and rotated per EXIF. */
    fun decodePhoto(item: VaultItem, maxSide: Int): Bitmap? {
        val bytes = openReader(item).use { it.readAll() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val deg = try {
            exifDegrees(ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
        } catch (e: Exception) { 0f }
        return if (deg != 0f) Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true) else bmp
    }

    /** Saves an edited photo. With [replace] the original item is swapped out (keeping its place), otherwise it is added as a copy. */
    fun saveEdited(bmp: Bitmap, original: VaultItem, replace: Boolean): VaultItem {
        requireWritable()
        val key = requireKey()
        val id = UUID.randomUUID().toString()
        itemsDir.mkdirs()
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos)
        val bytes = bos.toByteArray()
        val tmp = File(itemsDir, "$id.tmp")
        try {
            BufferedOutputStream(FileOutputStream(tmp)).use { VaultCrypto.encrypt(key, ByteArrayInputStream(bytes), it) }
            if (!tmp.renameTo(fileOf(id))) throw IOException("Could not store file")
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        try { thumbOf(id).writeBytes(VaultCrypto.encryptBytes(key, toJpeg(bmp, 360))) } catch (_: Exception) { }
        val stem = original.name.substringBeforeLast('.', original.name)
        val name = if (replace) "$stem.jpg" else "${stem}_edited.jpg"
        val item = VaultItem(id, name, "image/jpeg", bytes.size.toLong(), if (replace) original.added else System.currentTimeMillis(), false, 0L)
        synchronized(this) {
            items = if (replace) items.map { if (it.id == original.id) item else it } else items + item
            saveIndex()
        }
        if (replace) {
            fileOf(original.id).delete()
            thumbOf(original.id).delete()
            thumbs.remove(original.id)
        }
        return item
    }

    @Synchronized
    fun trash(ids: Set<String>) {
        val now = System.currentTimeMillis()
        items = items.map { if (it.id in ids) it.copy(deleted = now) else it }
        saveIndex()
    }

    @Synchronized
    fun restore(ids: Set<String>) {
        items = items.map { if (it.id in ids) it.copy(deleted = 0L) else it }
        saveIndex()
    }

    /** Permanently erases bin items older than [days]. */
    fun purgeExpired(days: Int) {
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        val ids = items.filter { it.deleted in 1 until cutoff }.map { it.id }.toSet()
        if (ids.isNotEmpty()) delete(ids)
    }

    fun emptyBin() {
        val ids = items.filter { it.deleted > 0 }.map { it.id }.toSet()
        if (ids.isNotEmpty()) delete(ids)
    }

    @Synchronized
    fun delete(ids: Set<String>) {
        ids.forEach {
            fileOf(it).delete()
            thumbOf(it).delete()
            thumbs.remove(it)
        }
        items = items.filter { it.id !in ids }
        saveIndex()
    }

    // ------------------------------------------------------------------ export (only used when sharing is unblocked)

    fun decryptTo(item: VaultItem, out: OutputStream) {
        val key = requireKey()
        BufferedInputStream(FileInputStream(fileOf(item.id))).use { VaultCrypto.decrypt(key, it, out) }
    }

    private fun safeName(name: String) = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "item" }

    /** Decrypts into the cache folder (removed when the vault locks) for the share sheet. */
    fun exportToCache(list: List<VaultItem>): List<File> {
        shareDir.mkdirs()
        val used = HashSet<String>()
        return list.map { item ->
            val base = safeName(item.name)
            val dot = base.lastIndexOf('.')
            val stem = if (dot > 0) base.substring(0, dot) else base
            val ext = if (dot > 0) base.substring(dot) else ""
            var name = base
            var n = 1
            while (!used.add(name)) {
                name = "$stem($n)$ext"
                n++
            }
            val f = File(shareDir, name)
            FileOutputStream(f).use { decryptTo(item, it) }
            f
        }
    }

    // ------------------------------------------------------------------ backup / restore

    /** Writes an encrypted backup. The vault key is wrapped with [password]; items are copied as stored. */
    fun writeBackup(out: OutputStream, password: String) {
        val key = requireKey()
        val salt = VaultCrypto.randomBytes(16)
        val wrapped = VaultCrypto.sealBlob(VaultCrypto.deriveKey(password, salt, BACKUP_ITER), key)
        val dos = DataOutputStream(BufferedOutputStream(out, 64 * 1024))
        dos.write(BACKUP_MAGIC)
        dos.writeInt(BACKUP_ITER)
        dos.write(salt)
        dos.writeInt(wrapped.size)
        dos.write(wrapped)
        val snapshot = items
        dos.writeInt(snapshot.size)
        for (item in snapshot) {
            val meta = VaultCrypto.sealBlob(key, item.toJson().toString().toByteArray())
            dos.writeInt(meta.size)
            dos.write(meta)
            val t = thumbOf(item.id)
            if (t.exists()) {
                dos.writeLong(t.length())
                FileInputStream(t).use { it.copyTo(dos) }
            } else dos.writeLong(0)
            val f = fileOf(item.id)
            dos.writeLong(f.length())
            FileInputStream(f).use { it.copyTo(dos) }
        }
        dos.flush()
    }

    private class Limited(private val src: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0) return -1
            val b = src.read()
            if (b >= 0) left--
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = src.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
        fun drain() { val buf = ByteArray(8192); while (read(buf, 0, buf.size) >= 0) { } }
    }

    /** Restores items from a backup into this vault (re-encrypted with this vault's key). Returns how many were added. */
    fun restoreBackup(input: InputStream, password: String): Int {
        requireWritable()
        val key = requireKey()
        val dis = DataInputStream(BufferedInputStream(input, 64 * 1024))
        val magic = ByteArray(4)
        dis.readFully(magic)
        if (!magic.contentEquals(BACKUP_MAGIC)) throw IOException("This is not a Nox Vault backup")
        val iter = dis.readInt()
        if (iter !in 10_000..2_000_000) throw IOException("This is not a valid Nox Vault backup")
        val salt = ByteArray(16).also { dis.readFully(it) }
        val wrappedLen = dis.readInt()
        if (wrappedLen !in 1..4096) throw IOException("This is not a valid Nox Vault backup")
        val wrapped = ByteArray(wrappedLen).also { dis.readFully(it) }
        val backupKey = try {
            VaultCrypto.openBlob(VaultCrypto.deriveKey(password, salt, iter), wrapped)
        } catch (e: Exception) { throw WrongBackupPasswordException() }

        itemsDir.mkdirs()
        val count = dis.readInt()
        if (count < 0 || count > 1_000_000) throw IOException("Backup is damaged")
        var added = 0
        repeat(count) {
            val metaLen = dis.readInt()
            if (metaLen !in 1..65536) throw IOException("Backup is damaged")
            val metaBytes = ByteArray(metaLen).also { dis.readFully(it) }
            val meta = VaultItem.fromJson(JSONObject(String(VaultCrypto.openBlob(backupKey, metaBytes))))
            if (!UUID_RE.matches(meta.id)) throw IOException("Backup is damaged")
            val thumbLen = dis.readLong()
            if (thumbLen < 0 || thumbLen > 8L * 1024 * 1024) throw IOException("Backup is damaged")
            val thumbPlain: ByteArray? = if (thumbLen > 0) {
                val enc = ByteArray(thumbLen.toInt()).also { dis.readFully(it) }
                try { VaultCrypto.decryptBytes(backupKey, enc) } catch (e: Exception) { null }
            } else null
            val itemLen = dis.readLong()
            if (itemLen < 0) throw IOException("Backup is damaged")
            val limited = Limited(dis, itemLen)
            if (items.any { it.id == meta.id }) {
                limited.drain()
            } else {
                val tmp = File(itemsDir, "${meta.id}.tmp")
                try {
                    BufferedOutputStream(FileOutputStream(tmp)).use { VaultCrypto.reencrypt(backupKey, limited, key, it) }
                    limited.drain()
                    if (!tmp.renameTo(fileOf(meta.id))) throw IOException("Could not store file")
                } catch (e: Exception) {
                    tmp.delete()
                    throw e
                }
                thumbPlain?.let { thumbOf(meta.id).writeBytes(VaultCrypto.encryptBytes(key, it)) }
                synchronized(this) {
                    items = items + meta
                    saveIndex()
                }
                added++
            }
        }
        backupKey.fill(0)
        return added
    }
}
