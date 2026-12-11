package com.androidprotect

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/**
 * Shared deduplication between WhatsAppMediaObserver (FileObserver) and
 * WhatsAppMediaStoreObserver (ContentObserver) so the same file isn't
 * uploaded twice.
 *
 * Keys are persisted to SharedPreferences so the dedup set survives
 * process restarts — prevents re-uploading media the service already
 * sent when Android kills and restarts the service.
 */
object MediaUploadDedup {
    private val uploaded = mutableSetOf<String>()
    private var prefs: SharedPreferences? = null

    /** Call once from AntiTheftService.onCreate() to load persisted keys. */
    fun init(context: Context) {
        prefs = context.getSharedPreferences("media_upload_dedup", Context.MODE_PRIVATE)
        synchronized(uploaded) {
            prefs?.getStringSet("keys", null)?.let { uploaded.addAll(it) }
        }
    }

    fun shouldUpload(file: File): Boolean {
        val pathKey = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        // Size+time key catches the same file under WhatsApp vs WhatsApp Business
        // folders (different paths/names, identical content).
        val sizeKey = "${file.length()}:${file.lastModified()}"
        synchronized(uploaded) {
            if (uploaded.contains(pathKey) || uploaded.contains(sizeKey)) return false
            uploaded.add(pathKey)
            uploaded.add(sizeKey)
            if (uploaded.size > 2000) {
                // Trim oldest 400 entries to stay within limit
                val trimmed = uploaded.drop(400).toMutableSet()
                uploaded.clear()
                uploaded.addAll(trimmed)
            }
            prefs?.edit()?.putStringSet("keys", uploaded.toSet())?.apply()
            return true
        }
    }
}
