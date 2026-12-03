package com.androidprotect.gravador.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.IBinder
import android.os.PowerManager
import com.androidprotect.gravador.MainActivity
import com.androidprotect.gravador.R
import com.androidprotect.gravador.data.ApiService
import com.androidprotect.gravador.data.PrefsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LiveCommandService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var commandPollJob: Job? = null
    private var liveStreamJob: Job? = null
    private var isLiveStreaming = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = PrefsManager(this)
        val deviceToken = prefs.deviceToken
        val linkToken = prefs.linkToken
        if (!deviceToken.isNullOrBlank() && !linkToken.isNullOrBlank()) {
            startCommandPolling(deviceToken, linkToken)
        } else {
            stopSelf()
        }
        return START_STICKY
    }

    private fun startCommandPolling(deviceToken: String, linkToken: String) {
        commandPollJob?.cancel()
        commandPollJob = serviceScope.launch {
            while (isActive) {
                try {
                    val cmd = ApiService.checkLiveCommand(deviceToken, linkToken)
                    if (cmd == "stream" && !isLiveStreaming) {
                        startLiveStream(deviceToken, linkToken)
                    } else if (cmd != "stream" && isLiveStreaming) {
                        stopLiveStream()
                    }
                } catch (_: Exception) {}
                delay(2_000)
            }
        }
    }

    private fun detectSupportedSampleRate(): Int {
        for (rate in intArrayOf(44_100, 16_000, 8_000)) {
            val r = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (r > 0) return rate
        }
        return 16_000
    }

    private fun startLiveStream(deviceToken: String, linkToken: String) {
        if (isLiveStreaming) return
        isLiveStreaming = true
        liveStreamJob = serviceScope.launch {
            val sampleRate = detectSupportedSampleRate()
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 4, sampleRate) // buffer >= 1s worth of audio
            )
            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                isLiveStreaming = false
                return@launch
            }
            audioRecord.startRecording()
            val chunkSamples = sampleRate / 2 // 0.5-second chunks for lower latency
            val buffer = ShortArray(chunkSamples)
            try {
                while (isActive && isLiveStreaming) {
                    var totalRead = 0
                    while (totalRead < chunkSamples && isActive) {
                        val read = audioRecord.read(buffer, totalRead, chunkSamples - totalRead)
                        if (read > 0) totalRead += read else break
                    }
                    if (totalRead > 0) {
                        val bytes = ByteArray(totalRead * 2)
                        for (i in 0 until totalRead) {
                            bytes[i * 2]     = (buffer[i].toInt() and 0xFF).toByte()
                            bytes[i * 2 + 1] = (buffer[i].toInt() shr 8 and 0xFF).toByte()
                        }
                        ApiService.sendLiveChunk(deviceToken, linkToken, bytes, sampleRate)
                    }
                }
            } finally {
                audioRecord.stop()
                audioRecord.release()
                isLiveStreaming = false
            }
        }
    }

    private fun stopLiveStream() {
        isLiveStreaming = false
        liveStreamJob?.cancel()
        liveStreamJob = null
    }

    override fun onDestroy() {
        commandPollJob?.cancel()
        stopLiveStream()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Gravador::LiveCommandLock")
            .apply { acquire(12 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun createNotificationChannel() {
        val ch = NotificationChannel(
            CH_ID,
            "Monitoramento em segundo plano",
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
            .setContentTitle("AndroidProtect ativo")
            .setContentText("Monitoramento em segundo plano")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CH_ID = "live_command_channel"
        private const val NOTIF_ID = 1002
    }
}
