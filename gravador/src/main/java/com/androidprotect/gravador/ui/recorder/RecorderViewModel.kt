package com.androidprotect.gravador.ui.recorder

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.androidprotect.gravador.data.ApiResult
import com.androidprotect.gravador.data.ApiService
import com.androidprotect.gravador.data.PrefsManager
import com.androidprotect.gravador.service.RecorderService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.androidprotect.gravador.util.ExternalSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed class UploadState {
    object Idle : UploadState()
    object Uploading : UploadState()
    data class Done(val ok: Boolean) : UploadState()
}

class RecorderViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = PrefsManager(app)
    private val recordingsDir = File(app.filesDir, "recordings").apply { mkdirs() }

    private var service: RecorderService? = null
    private var timerJob: Job? = null

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs

    private val _amplitude = MutableStateFlow(0)
    val amplitude: StateFlow<Int> = _amplitude

    private val _uploadState = MutableStateFlow<UploadState>(UploadState.Idle)
    val uploadState: StateFlow<UploadState> = _uploadState

    // waveform history
    private val _waveform = MutableStateFlow(List(60) { 0 })
    val waveform: StateFlow<List<Int>> = _waveform

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as RecorderService.LocalBinder).getService()
            service?.amplitudeListener = { amp ->
                _amplitude.value = amp
                _waveform.value = (_waveform.value.drop(1) + amp)
            }
            val deviceToken = prefs.deviceToken
            val linkToken = prefs.linkToken
            if (!deviceToken.isNullOrBlank() && !linkToken.isNullOrBlank()) {
                service?.startCommandPolling(deviceToken, linkToken)
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service?.stopCommandPolling()
            service = null
        }
    }

    fun bindService() {
        val intent = Intent(getApplication(), RecorderService::class.java)
        getApplication<Application>().bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    fun unbindService() {
        runCatching { getApplication<Application>().unbindService(connection) }
    }

    fun toggleRecording() {
        val svc = service ?: return
        if (svc.isRecording) {
            val file = svc.stopRecording()
            _isRecording.value = false
            timerJob?.cancel()
            _elapsedMs.value = 0L
            _waveform.value = List(60) { 0 }
            if (file != null) {
                viewModelScope.launch(Dispatchers.IO) {
                    ExternalSaver.copyToPublicMusic(getApplication(), file)
                }
                maybeUpload(file)
            }
        } else {
            _uploadState.value = UploadState.Idle
            val file = svc.startRecording(recordingsDir) ?: return
            _isRecording.value = true
            startTimer(svc)
        }
    }

    private fun startTimer(svc: RecorderService) {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                _elapsedMs.value = svc.elapsedMs()
                delay(500)
            }
        }
    }

    private fun maybeUpload(file: File) {
        val linkToken = prefs.linkToken
        val deviceToken = prefs.deviceToken ?: linkToken  // fallback to linkToken for legacy
        if (linkToken.isNullOrBlank() || deviceToken.isNullOrBlank()) return
        _uploadState.value = UploadState.Uploading
        viewModelScope.launch {
            val result = ApiService.uploadAudio(deviceToken, linkToken, file)
            _uploadState.value = UploadState.Done(result is ApiResult.Success)
        }
    }

    override fun onCleared() {
        unbindService()
        timerJob?.cancel()
        super.onCleared()
    }
}
