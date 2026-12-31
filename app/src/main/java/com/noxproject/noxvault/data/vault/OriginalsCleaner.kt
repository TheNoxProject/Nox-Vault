package com.noxproject.noxvault.data.vault

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore

/** Best-effort removal of the original photos/videos after they were safely encrypted into the vault. */
object OriginalsCleaner {

    /** Tries direct deletion. Returns the URIs that could not be deleted without asking the user. */
    fun deleteQuietly(ctx: Context, uris: List<Uri>): List<Uri> {
        val failed = ArrayList<Uri>()
        for (u in uris) {
            var ok = false
            try {
                if (DocumentsContract.isDocumentUri(ctx, u)) ok = DocumentsContract.deleteDocument(ctx.contentResolver, u)
            } catch (_: Exception) { }
            if (!ok) {
                try { ok = ctx.contentResolver.delete(u, null, null) > 0 } catch (_: Exception) { }
            }
            if (!ok) failed += u
        }
        return failed
    }

    private fun toMediaUri(u: Uri): Uri? {
        if (u.authority == "media") return u
        if (u.authority == "com.android.providers.media.documents") {
            val parts = try { DocumentsContract.getDocumentId(u).split(":") } catch (e: Exception) { return null }
            if (parts.size == 2) {
                val id = parts[1].toLongOrNull() ?: return null
                return when (parts[0]) {
                    "image" -> ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    "video" -> ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    else -> null
                }
            }
        }
        return null
    }

    /** Android 11+: one system confirmation dialog that deletes the given gallery items. */
    fun systemDeleteRequest(ctx: Context, uris: List<Uri>): IntentSender? {
        if (Build.VERSION.SDK_INT < 30) return null
        val media = uris.mapNotNull { toMediaUri(it) }
        if (media.isEmpty()) return null
        return try {
            MediaStore.createDeleteRequest(ctx.contentResolver, media).intentSender
        } catch (e: Exception) { null }
    }
}
