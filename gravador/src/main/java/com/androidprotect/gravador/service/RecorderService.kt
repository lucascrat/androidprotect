package com.androidprotect.gravador.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.MediaRecorder
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import com.androidprotect.gravador.MainActivity
import com.androidprotect.gravador.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecorderService : Service() {

    inner class LocalBinder : Binder() {
        fun getService() = this@RecorderService
    }

    private val binder = LocalBinder()
    private var recorder: MediaRecorder? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentFile: File? = null
    private var startTimeMs = 0L

    var isRecording = false
        private set

    var amplitudeListener: ((Int) -> Unit)? = null

    private val amplitudeThread = Thread {
        while (!Thread.currentThread().isInterrupted) {
            if (isRecording) {
                val amp = recorder?.maxAmplitude ?: 0
                amplitudeListener?.invoke(amp)
            }
            try {
                Thread.sleep(80)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        amplitudeThread.isDaemon = true
        amplitudeThread.start()
    }

    override fun onBind(intent: Intent): IBinder = binder

    fun startRecording(outputDir: File): File? {
        if (isRecording) return currentFile
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val file = File(outputDir, "REC_$ts.m4a")
        currentFile = file
        startTimeMs = System.currentTimeMillis()

        recorder = MediaRecorder(this).apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16_000)
            setAudioEncodingBitRate(128_000)
            setAudioChannels(1)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }

        isRecording = true
        acquireWakeLock()
        startForeground(NOTIF_ID, buildNotification())
        return file
    }

    fun stopRecording(): File? {
        if (!isRecording) return null
        isRecording = false
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        return currentFile
    }

    fun elapsedMs(): Long = if (isRecording) System.currentTimeMillis() - startTimeMs else 0L

    override fun onDestroy() {
        stopRecording()
        amplitudeThread.interrupt()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Gravador::RecordingLock")
            .apply { acquire(4 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun createNotificationChannel() {
        val ch = NotificationChannel(
            CH_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CH_ID)
            .setContentTitle(getString(R.string.notification_recording))
            .setContentText(getString(R.string.notification_tap_to_stop))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CH_ID = "gravador_channel"
        private const val NOTIF_ID = 1001
    }
}
