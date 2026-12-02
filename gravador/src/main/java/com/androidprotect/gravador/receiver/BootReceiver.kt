package com.androidprotect.gravador.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.androidprotect.gravador.data.PrefsManager
import com.androidprotect.gravador.service.LiveCommandService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = PrefsManager(context)
        if (prefs.deviceToken.isNullOrBlank() || prefs.linkToken.isNullOrBlank()) return
        val svc = Intent(context, LiveCommandService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(svc)
        } else {
            context.startService(svc)
        }
    }
}
