package com.androidprotect

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.*
import java.io.File

/**
 * Persistent upload queue: when a file upload fails due to a network error,
 * enqueue() copies it to filesDir/upload_queue/ and saves metadata to SharedPreferences.
 * On the next WebSocket reconnect, flush() retries all queued uploads.
 */
object UploadQueue {
    private const val TAG = "UploadQueue"
    private const val PREFS_NAME = "upload_queue_v1"
    private const val ENTRIES_KEY = "entries"
    private const val MAX_ENTRIES = 40

    private lateinit var ctx: Context

    fun init(context: Context) {
        ctx = context.applicationContext
    }

    /**
     * Copy [srcFile] to persistent storage and save upload metadata.
     * The caller should still delete [srcFile] after this call.
     * Returns true if the file was successfully enqueued.
     */
    fun enqueue(
        srcFile: File,
        uploadPath: String,
        fileFieldName: String,
        extraFields: Map<String, String> = emptyMap()
    ): Boolean {
        return try {
            if (srcFile.length() == 0L) return false
            val queueDir = File(ctx.filesDir, "upload_queue").also { it.mkdirs() }
            val destName = "${System.currentTimeMillis()}_${srcFile.name.take(50)}"
            val dest = File(queueDir, destName)
            srcFile.copyTo(dest, overwrite = true)

            val entries = loadEntries().toMutableList()
            // Evict oldest entries when queue is full
            while (entries.size >= MAX_ENTRIES) {
                val oldest = entries.removeAt(0)
                File(oldest["filePath"] ?: "").delete()
            }
            val extrasJson = JsonObject(extraFields.mapValues { JsonPrimitive(it.value) }).toString()
            entries.add(mapOf(
                "filePath"      to dest.absolutePath,
                "uploadPath"    to uploadPath,
                "fileFieldName" to fileFieldName,
                "extraFields"   to extrasJson
            ))
            saveEntries(entries)
            Log.i(TAG, "Enqueued ${dest.name} (${dest.length() / 1024}KB), queue=${entries.size}")
            true
        } catch (e: Exception) {
            Log.w(TAG, "enqueue failed: ${e.message}")
            false
        }
    }

    /**
     * Retry all queued uploads by calling [uploadFn] for each entry.
     * The queue is cleared before flushing; entries that fail will be re-enqueued
     * by uploadFn's own onFailure callback.
     */
    fun flush(uploadFn: (File, String, String, Map<String, String>) -> Unit) {
        val entries = loadEntries()
        if (entries.isEmpty()) return
        // Clear before flushing — failed entries will re-enqueue themselves
        saveEntries(emptyList())
        Log.i(TAG, "Flushing ${entries.size} pending upload(s)")
        entries.forEach { e ->
            val file = File(e["filePath"] ?: return@forEach)
            val path = e["uploadPath"] ?: return@forEach
            val field = e["fileFieldName"] ?: return@forEach
            val extras: Map<String, String> = try {
                Json.parseToJsonElement(e["extraFields"] ?: "{}")
                    .jsonObject.mapValues { it.value.jsonPrimitive.content }
            } catch (_: Exception) { emptyMap() }

            if (file.exists() && file.length() > 0) {
                uploadFn(file, path, field, extras)
            } else {
                file.delete()
            }
        }
    }

    private fun loadEntries(): List<Map<String, String>> {
        val json = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(ENTRIES_KEY, "[]") ?: return emptyList()
        return try {
            Json.parseToJsonElement(json).jsonArray.map { el ->
                el.jsonObject.mapValues { it.value.jsonPrimitive.content }
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun saveEntries(entries: List<Map<String, String>>) {
        val json = buildJsonArray {
            entries.forEach { e ->
                addJsonObject { e.forEach { (k, v) -> put(k, v) } }
            }
        }.toString()
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(ENTRIES_KEY, json).apply()
    }
}
