// ui/CameraScreen.kt
package com.photosphere.camera.ui

import android.content.Context
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.photosphere.camera.camera.PhotoSphereCapture
import com.photosphere.camera.camera.SensorManager
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraExecutor by remember { mutableStateOf<ExecutorService?>(null) }
    
    var isCapturing by remember { mutableStateOf(false) }
    var capturedImages by remember { mutableStateOf(0) }
    var totalImages by remember { mutableStateOf(24) }
    var isProcessing by remember { mutableStateOf(false) }
    
    val photoSphereCapture = remember { PhotoSphereCapture(context) }
    val sensorManager = remember { SensorManager(context) }
    
    var orientationData by remember { mutableStateOf(SensorManager.OrientationData(0f, 0f, 0f)) }
    
    LaunchedEffect(Unit) {
        cameraExecutor = Executors.newSingleThreadExecutor()
        sensorManager.startListening { data ->
            orientationData = data
        }
    }
    
    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor?.shutdown()
            sensorManager.stopListening()
        }
    }
    
    Box(modifier = Modifier.fillMaxSize()) {
        // Camera Preview
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
            },
            modifier = Modifier.fillMaxSize()
        ) { previewView ->
            scope.launch {
                val cameraProvider = ProcessCameraProvider.getInstance(context).get()
                startCamera(
                    cameraProvider,
                    previewView,
                    lifecycleOwner,
                    context
                ) { cam, imgCapture ->
                    camera = cam
                    imageCapture = imgCapture
                }
            }
        }
        
        // Orientation Guide Overlay
        OrientationGuideOverlay(
            orientationData = orientationData,
            modifier = Modifier.fillMaxSize()
        )
        
        // Progress Indicator
        if (isCapturing) {
            LinearProgressIndicator(
                progress = capturedImages.toFloat() / totalImages,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .align(Alignment.TopCenter)
            )
        }
        
        // Processing Indicator
        if (isProcessing) {
            Card(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Processing Photo Sphere...")
                }
            }
        }
        
        // Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isCapturing) {
                Text(
                    text = "Images: $capturedImages / $totalImages",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Stop/Cancel button
                if (isCapturing) {
                    FloatingActionButton(
                        onClick = {
                            isCapturing = false
                            capturedImages = 0
                            photoSphereCapture.cancelCapture()
                        },
                        containerColor = MaterialTheme.colorScheme.error
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop")
                    }
                }
                
                // Main capture button
                FloatingActionButton(
                    onClick = {
                        when {
                            isProcessing -> { /* Do nothing */ }
                            isCapturing -> {
                                // Take next photo
                                imageCapture?.let { capture ->
                                    scope.launch {
                                        photoSphereCapture.captureImage(
                                            capture,
                                            cameraExecutor!!,
                                            orientationData
                                        ) { success ->
                                            if (success) {
                                                capturedImages++
                                                if (capturedImages >= totalImages) {
                                                    isCapturing = false
                                                    isProcessing = true
                                                    
                                                    // Start stitching process
                                                    scope.launch {
                                                        val result = photoSphereCapture.processPhotoSphere()
                                                        isProcessing = false
                                                        capturedImages = 0
                                                        // Handle result (show success/error message)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            else -> {
                                // Start capture session
                                isCapturing = true
                                capturedImages = 0
                                photoSphereCapture.startCapture()
                            }
                        }
                    },
                    modifier = Modifier.size(72.dp)
                ) {
                    when {
                        isProcessing -> CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        isCapturing -> Icon(
                            Icons.Default.Camera,
                            contentDescription = "Capture",
                            modifier = Modifier.size(32.dp)
                        )
                        else -> Icon(
                            Icons.Default.Camera,
                            contentDescription = "Start Capture",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                
                // Complete button
                if (isCapturing && capturedImages >= totalImages) {
                    FloatingActionButton(
                        onClick = {
                            isCapturing = false
                            isProcessing = true
                            scope.launch {
                                val result = photoSphereCapture.processPhotoSphere()
                                isProcessing = false
                                capturedImages = 0
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.tertiary
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Complete")
                    }
                }
            }
        }
    }
}

@Composable
fun OrientationGuideOverlay(
    orientationData: SensorManager.OrientationData,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        drawOrientationGuide(orientationData)
    }
}

fun DrawScope.drawOrientationGuide(orientationData: SensorManager.OrientationData) {
    val centerX = size.width / 2
    val centerY = size.height / 2
    val radius = 100f
    
    // Draw orientation circle
    drawCircle(
        color = Color.White.copy(alpha = 0.3f),
        radius = radius,
        center = androidx.compose.ui.geometry.Offset(centerX, centerY),
        style = Stroke(width = 2.dp.toPx())
    )
    
    // Draw orientation indicator
    val indicatorX = centerX + (orientationData.azimuth * radius / 180f)
    val indicatorY = centerY + (orientationData.pitch * radius / 90f)
    
    drawCircle(
        color = Color.Red,
        radius = 8f,
        center = androidx.compose.ui.geometry.Offset(indicatorX, indicatorY)
    )
}

private suspend fun startCamera(
    cameraProvider: ProcessCameraProvider,
    previewView: PreviewView,
    lifecycleOwner: LifecycleOwner,
    context: Context,
    onCameraReady: (Camera, ImageCapture) -> Unit
) {
    try {
        cameraProvider.unbindAll()
        
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
        
        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        
        preview.setSurfaceProvider(previewView.surfaceProvider)
        
        val camera = cameraProvider.bindToLifecycle(
            lifecycleOwner,
            cameraSelector,
            preview,
            imageCapture
        )
        
        onCameraReady(camera, imageCapture)
        
    } catch (exc: Exception) {
        // Handle camera initialization error
    }
}