package com.androidprotect.gravador.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

object ExternalSaver {

    fun copyToPublicMusic(context: Context, file: File): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            copyViaMediaStore(context, file)
        else
            copyToLegacyStorage(file)

    private fun copyViaMediaStore(context: Context, file: File): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH,
                Environment.DIRECTORY_MUSIC + "/Gravador")
        }
        val uri = context.contentResolver
            .insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: return false
        return runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            true
        }.getOrElse { false }
    }

    private fun copyToLegacyStorage(file: File): Boolean {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "Gravador"
        ).apply { mkdirs() }
        return runCatching {
            file.copyTo(File(dir, file.name), overwrite = true)
            true
        }.getOrElse { false }
    }
}
