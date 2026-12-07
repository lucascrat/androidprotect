package com.androidprotect.gravador.ui.player

import android.app.Application
import android.media.MediaPlayer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class Recording(val file: File, val durationMs: Long)

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val recordingsDir = File(app.filesDir, "recordings")

    private val _recordings = MutableStateFlow<List<Recording>>(emptyList())
    val recordings: StateFlow<List<Recording>> = _recordings

    private val _playingFile = MutableStateFlow<File?>(null)
    val playingFile: StateFlow<File?> = _playingFile

    private val _progressMs = MutableStateFlow(0L)
    val progressMs: StateFlow<Long> = _progressMs

    private var player: MediaPlayer? = null
    private var progressJob: Job? = null

    init { loadRecordings() }

    fun loadRecordings() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val files = recordingsDir.listFiles()
                    ?.filter { it.extension == "m4a" }
                    ?.sortedByDescending { it.lastModified() }
                    ?: emptyList()
                files.map { f ->
                    val dur = runCatching {
                        val mp = MediaPlayer()
                        try {
                            mp.setDataSource(f.absolutePath)
                            mp.prepare()
                            mp.duration.toLong()
                        } finally {
                            runCatching { mp.release() }
                        }
                    }.getOrElse { 0L }
                    Recording(f, dur)
                }
            }
            _recordings.value = result
        }
    }

    fun togglePlay(file: File) {
        if (_playingFile.value == file) {
            stopPlayback()
        } else {
            startPlayback(file)
        }
    }

    private fun startPlayback(file: File) {
        stopPlayback()
        _playingFile.value = file
        _progressMs.value = 0L
        val mp = MediaPlayer()
        player = mp
        mp.setDataSource(file.absolutePath)
        mp.setOnPreparedListener { prepared ->
            prepared.start()
            progressJob = viewModelScope.launch {
                while (isActive) {
                    _progressMs.value = player?.currentPosition?.toLong() ?: 0L
                    delay(200)
                }
            }
        }
        mp.setOnCompletionListener { stopPlayback() }
        mp.prepareAsync()
    }

    fun stopPlayback() {
        progressJob?.cancel()
        player?.let { mp ->
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
        player = null
        _playingFile.value = null
        _progressMs.value = 0L
    }

    fun delete(recording: Recording) {
        stopPlayback()
        recording.file.delete()
        loadRecordings()
    }

    override fun onCleared() {
        stopPlayback()
        super.onCleared()
    }
}
