// camera/PhotoSphereCapture.kt
package com.photosphere.camera.camera

import android.content.Context
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import com.photosphere.camera.processing.ImageStitcher
import com.photosphere.camera.processing.XMPMetadataWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService

class PhotoSphereCapture(private val context: Context) {
    
    private val capturedImages = mutableListOf<CapturedImage>()
    private val imageStitcher = ImageStitcher(context)
    private val xmpWriter = XMPMetadataWriter()
    
    data class CapturedImage(
        val file: File,
        val orientation: SensorManager.OrientationData,
        val timestamp: Long
    )
    
    fun startCapture() {
        capturedImages.clear()
    }
    
    fun cancelCapture() {
        // Clean up captured images
        capturedImages.forEach { it.file.delete() }
        capturedImages.clear()
    }
    
    suspend fun captureImage(
        imageCapture: ImageCapture,
        executor: ExecutorService,
        orientationData: SensorManager.OrientationData,
        onResult: (Boolean) -> Unit
    ) {
        withContext(Dispatchers.IO) {
            try {
                val timestamp = System.currentTimeMillis()
                val photoFile = createImageFile(timestamp)
                
                val outputFileOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
                
                imageCapture.takePicture(
                    outputFileOptions,
                    executor,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                            capturedImages.add(
                                CapturedImage(
                                    file = photoFile,
                                    orientation = orientationData,
                                    timestamp = timestamp
                                )
                            )
                            onResult(true)
                        }
                        
                        override fun onError(exception: ImageCaptureException) {
                            photoFile.delete()
                            onResult(false)
                        }
                    }
                )
            } catch (e: Exception) {
                onResult(false)
            }
        }
    }
    
    suspend fun processPhotoSphere(): PhotoSphereResult {
        return withContext(Dispatchers.IO) {
            try {
                if (capturedImages.isEmpty()) {
                    return@withContext PhotoSphereResult.Error("No images captured")
                }
                
                // Step 1: Prepare images for stitching
                val imagePaths = capturedImages.map { it.file.absolutePath }
                val orientations = capturedImages.map { it.orientation }
                
                // Step 2: Stitch images together
                val stitchedImagePath = imageStitcher.stitchImages(imagePaths, orientations)
                    ?: return@withContext PhotoSphereResult.Error("Failed to stitch images")
                
                // Step 3: Add XMP metadata for photo sphere
                val finalImagePath = addPhotoSphereMetadata(stitchedImagePath)
                    ?: return@withContext PhotoSphereResult.Error("Failed to add metadata")
                
                // Step 4: Clean up temporary files
                capturedImages.forEach { it.file.delete() }
                File(stitchedImagePath).delete()
                capturedImages.clear()
                
                PhotoSphereResult.Success(finalImagePath)
                
            } catch (e: Exception) {
                PhotoSphereResult.Error("Processing failed: ${e.message}")
            }
        }
    }
    
    private fun createImageFile(timestamp: Long): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.getDefault()).format(Date(timestamp))
        val imageFileName = "SPHERE_${timeStamp}_"
        val storageDir = File(context.getExternalFilesDir(null), "photosphere_temp")
        storageDir.mkdirs()
        return File.createTempFile(imageFileName, ".jpg", storageDir)
    }
    
    private suspend fun addPhotoSphereMetadata(imagePath: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val finalFile = File(context.getExternalFilesDir("PhotoSpheres"), "PhotoSphere_$timestamp.jpg")
                finalFile.parentFile?.mkdirs()
                
                val success = xmpWriter.addPhotoSphereMetadata(
                    sourceImagePath = imagePath,
                    targetImagePath = finalFile.absolutePath,
                    metadata = XMPMetadataWriter.PhotoSphereMetadata(
                        projectionType = "equirectangular",
                        usePanoramaViewer = true,
                        stitchingSoftware = "PhotoSphere Camera App",
                        croppedAreaImageWidthPixels = null, // Will be set automatically
                        croppedAreaImageHeightPixels = null,
                        fullPanoWidthPixels = null,
                        fullPanoHeightPixels = null,
                        croppedAreaLeftPixels = 0,
                        croppedAreaTopPixels = 0,
                        poseHeadingDegrees = 0.0,
                        posePitchDegrees = 0.0,
                        poseRollDegrees = 0.0,
                        initialViewHeadingDegrees = 0.0,
                        initialViewPitchDegrees = 0.0,
                        initialViewRollDegrees = 0.0,
                        initialHorizontalFovDegrees = 75.0,
                        initialVerticalFovDegrees = 50.0
                    )
                )
                
                if (success) finalFile.absolutePath else null
                
            } catch (e: Exception) {
                null
            }
        }
    }
    
    sealed class PhotoSphereResult {
        data class Success(val imagePath: String) : PhotoSphereResult()
        data class Error(val message: String) : PhotoSphereResult()
    }
}