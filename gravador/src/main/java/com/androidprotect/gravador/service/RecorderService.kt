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
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import com.androidprotect.gravador.MainActivity
import com.androidprotect.gravador.R
import com.androidprotect.gravador.data.ApiService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var commandPollJob: Job? = null
    private var liveStreamJob: Job? = null
    var isLiveStreaming = false
        private set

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
        // Start as foreground immediately so Android won't kill the service
        // while the user is doing other things between recordings.
        startForeground(NOTIF_ID, buildStandbyNotification())
        amplitudeThread.isDaemon = true
        amplitudeThread.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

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
        // Update notification to show "recording" state
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification())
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
        // Go back to standby notification instead of removing foreground entirely
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildStandbyNotification())
        return currentFile
    }

    fun elapsedMs(): Long = if (isRecording) System.currentTimeMillis() - startTimeMs else 0L

    fun startCommandPolling(deviceToken: String, linkToken: String) {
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

    fun stopCommandPolling() {
        commandPollJob?.cancel()
        commandPollJob = null
        stopLiveStream()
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
        stopRecording()
        stopCommandPolling()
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

    private fun buildPendingIntent() = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildStandbyNotification(): Notification =
        Notification.Builder(this, CH_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Pronto para gravar")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(buildPendingIntent())
            .setOngoing(true)
            .build()

    private fun buildNotification(): Notification =
        Notification.Builder(this, CH_ID)
            .setContentTitle(getString(R.string.notification_recording))
            .setContentText(getString(R.string.notification_tap_to_stop))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(buildPendingIntent())
            .setOngoing(true)
            .build()

    companion object {
        private const val CH_ID = "gravador_channel"
        private const val NOTIF_ID = 1001
    }
}
