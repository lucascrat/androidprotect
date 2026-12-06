package com.androidprotect.gravador.receiver

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.androidprotect.gravador.data.PrefsManager
import com.androidprotect.gravador.service.LiveCommandService
import com.androidprotect.gravador.service.RecorderService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        // Android 14+: foreground service with microphone type requires RECORD_AUDIO before start
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        fun start(cls: Class<*>) {
            val svc = Intent(context, cls)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc)
            } else {
                context.startService(svc)
            }
        }
        // Always start the recorder service so it's ready in background
        start(RecorderService::class.java)
        // Start live command service only when device is registered
        val prefs = PrefsManager(context)
        if (!prefs.deviceToken.isNullOrBlank() && !prefs.linkToken.isNullOrBlank()) {
            start(LiveCommandService::class.java)
        }
    }
}
