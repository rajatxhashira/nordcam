package com.nordcam.ui

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun CameraScreen(vm: CameraViewModel) {
    val state by vm.state.collectAsState()
    val night by vm.night.collectAsState()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // 4:3 sensor buffer shown in portrait => 3:4 view (Camera2 applies the rotation transform).
        AndroidView(
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().aspectRatio(3f / 4f).padding(top = 24.dp),
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { vm.start(st) }
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { vm.stop(); return true }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            })
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when (val s = state) {
                    UiState.Idle -> ""
                    UiState.Capturing -> "Hold still..."
                    UiState.Processing -> "Processing"
                    is UiState.Saved -> "Saved in ${s.ms} ms"
                    is UiState.Error -> s.msg
                }, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Night", color = Color.White); Spacer(Modifier.width(8.dp))
                Switch(checked = night, onCheckedChange = vm::setNight)
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.size(76.dp).clip(CircleShape).background(Color.White).clickable { vm.shutter() },
                contentAlignment = Alignment.Center,
            ) { if (state == UiState.Processing || state == UiState.Capturing) CircularProgressIndicator(color = Color.Black) }
        }
    }
}
