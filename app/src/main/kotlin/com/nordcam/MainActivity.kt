package com.nordcam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.nordcam.ui.CameraScreen
import com.nordcam.ui.CameraViewModel

class MainActivity : ComponentActivity() {
    private val vm: CameraViewModel by viewModels()
    private val granted = mutableStateOf(false)
    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted.value = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        granted.value = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (!granted.value) askCamera.launch(Manifest.permission.CAMERA)
        setContent { if (granted.value) CameraScreen(vm) else Text("Camera permission required") }
    }
}
