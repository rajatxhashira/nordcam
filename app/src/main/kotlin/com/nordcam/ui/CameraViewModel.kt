package com.nordcam.ui

import android.app.Application
import android.graphics.SurfaceTexture
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nordcam.camera.CameraController
import com.nordcam.processing.FrameMerger
import com.nordcam.storage.MediaStoreSaver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface UiState {
    data object Idle : UiState
    data object Capturing : UiState
    data object Processing : UiState
    data class Saved(val uri: Uri, val ms: Long) : UiState
    data class Error(val msg: String) : UiState
}

class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val controller = CameraController(app)
    private val merger = FrameMerger()
    private val saver = MediaStoreSaver(app)
    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state
    private val _night = MutableStateFlow(false)
    val night: StateFlow<Boolean> = _night

    fun setNight(on: Boolean) { _night.value = on }

    fun start(t: SurfaceTexture) = viewModelScope.launch {
        try { controller.start(t) } catch (e: Exception) { _state.value = UiState.Error(e.message ?: "camera failed") }
    }
    fun stop() = controller.stop()

    fun shutter() {
        if (_state.value is UiState.Capturing || _state.value is UiState.Processing) return
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            try {
                _state.value = UiState.Capturing
                val burst = controller.captureBurst(_night.value)
                _state.value = UiState.Processing
                val bmp = merger.merge(burst.frames, controller.caps.sensorOrientation)
                val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saver.saveJpeg(bmp) }
                _state.value = UiState.Saved(uri, System.currentTimeMillis() - t0)
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: "capture failed")
            }
        }
    }
}
