// processing/ImageStitcher.kt
package com.photosphere.camera.processing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.photosphere.camera.camera.SensorManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.*

class ImageStitcher(private val context: Context) {
    
    // Simple feature point for basic stitching
    data class FeaturePoint(
        val x: Float,
        val y: Float,
        val descriptor: FloatArray = FloatArray(128) // Simplified descriptor
    )
    
    data class ImageMatch(
        val sourceIndex: Int,
        val targetIndex: Int,
        val sourcePoints: List<FeaturePoint>,
        val targetPoints: List<FeaturePoint>,
        val confidence: Float
    )
    
    suspend fun stitchImages(
        imagePaths: List<String>,
        orientations: List<SensorManager.OrientationData>
    ): String? {
        return withContext(Dispatchers.IO) {
            try {
                if (imagePaths.size != orientations.size) {
                    return@withContext null
                }
                
                // Load and prepare images
                val images = imagePaths.map { path ->
                    BitmapFactory.decodeFile(path) ?: return@withContext null
                }
                
                // Create equirectangular projection
                val equirectangularImage = createEquirectangularProjection(images, orientations)
                    ?: return@withContext null
                
                // Save the stitched image
                val outputFile = File(context.getExternalFilesDir("temp"), "stitched_${System.currentTimeMillis()}.jpg")
                outputFile.parentFile?.mkdirs()
                
                FileOutputStream(outputFile).use { out ->
                    equirectangularImage.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
                
                // Clean up bitmaps
                images.forEach { it.recycle() }
                equirectangularImage.recycle()
                
                outputFile.absolutePath
                
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }
    
    private fun createEquirectangularProjection(
        images: List<Bitmap>,
        orientations: List<SensorManager.OrientationData>
    ): Bitmap? {
        // Standard equirectangular dimensions (2:1 ratio)
        val outputWidth = 4096
        val outputHeight = 2048
        
        val outputBitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outputBitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        
        // Clear canvas with black
        canvas.drawColor(android.graphics.Color.BLACK)
        
        // Project each image onto the equirectangular surface
        for (i in images.indices) {
            val image = images[i]
            val orientation = orientations[i]
            
            // Calculate the position and size of this image in the equirectangular projection
            val projectedImage = projectImageToEquirectangular(
                image,
                orientation,
                outputWidth,
                outputHeight
            )
            
            if (projectedImage != null) {
                // Blend the image onto the canvas
                blendImageOntoCanvas(canvas, projectedImage, paint)
                projectedImage.recycle()
            }
        }
        
        return outputBitmap
    }
    
    private fun projectImageToEquirectangular(
        image: Bitmap,
        orientation: SensorManager.OrientationData,
        outputWidth: Int,
        outputHeight: Int
    ): Bitmap? {
        try {
            val imageWidth = image.width
            val imageHeight = image.height
            
            // Calculate field of view (assuming typical smartphone camera)
            val horizontalFOV = 70.0 // degrees
            val verticalFOV = 55.0   // degrees
            
            // Convert orientation to spherical coordinates
            val azimuth = orientation.azimuthDegreesNormalized
            val elevation = -orientation.pitchDegrees // Invert for elevation
            val roll = orientation.rollDegrees
            
            // Calculate the projected size and position
            val projectedWidth = (outputWidth * horizontalFOV / 360.0).toInt()
            val projectedHeight = (outputHeight * verticalFOV / 180.0).toInt()
            
            // Calculate center position in equirectangular space
            val centerX = (azimuth / 360.0 * outputWidth).toInt()
            val centerY = ((90.0 - elevation) / 180.0 * outputHeight).toInt()
            
            // Create transformation matrix
            val matrix = Matrix()
            
            // Scale the image to projected size
            val scaleX = projectedWidth.toFloat() / imageWidth
            val scaleY = projectedHeight.toFloat() / imageHeight
            matrix.setScale(scaleX, scaleY)
            
            // Apply roll rotation
            matrix.postRotate(roll, projectedWidth / 2f, projectedHeight / 2f)
            
            // Translate to final position
            matrix.postTranslate(
                (centerX - projectedWidth / 2).toFloat(),
                (centerY - projectedHeight / 2).toFloat()
            )
            
            // Create the projected bitmap
            val projectedBitmap = Bitmap.createBitmap(
                outputWidth,
                outputHeight,
                Bitmap.Config.ARGB_8888
            )
            
            val canvas = Canvas(projectedBitmap)
            canvas.drawBitmap(image, matrix, Paint(Paint.ANTI_ALIAS_FLAG))
            
            return projectedBitmap
            
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }
    
    private fun blendImageOntoCanvas(canvas: Canvas, image: Bitmap, paint: Paint) {
        // Simple alpha blending - could be improved with more sophisticated blending
        paint.alpha = 180 // Semi-transparent for blending
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_OVER)
        canvas.drawBitmap(image, 0f, 0f, paint)
    }
    
    // Simplified feature detection for basic stitching verification
    private fun extractFeatures(bitmap: Bitmap): List<FeaturePoint> {
        val features = mutableListOf<FeaturePoint>()
        val width = bitmap.width
        val height = bitmap.height
        
        // Simple corner detection using brightness gradients
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        
        val step = 20 // Sample every 20 pixels
        
        for (y in step until height - step step step) {
            for (x in step until width - step step step) {
                val cornerStrength = calculateCornerStrength(pixels, x, y, width, height)
                
                if (cornerStrength > 0.1f) { // Threshold for corner detection
                    features.add(FeaturePoint(x.toFloat(), y.toFloat()))
                }
            }
        }
        
        return features.take(100) // Limit to top 100 features
    }
    
    private fun calculateCornerStrength(
        pixels: IntArray,
        x: Int,
        y: Int,
        width: Int,
        height: Int
    ): Float {
        if (x < 1 || y < 1 || x >= width - 1 || y >= height - 1) return 0f
        
        val center = y * width + x
        val left = y * width + (x - 1)
        val right = y * width + (x + 1)
        val top = (y - 1) * width + x
        val bottom = (y + 1) * width + x
        
        // Calculate gradients
        val gx = getBrightness(pixels[right]) - getBrightness(pixels[left])
        val gy = getBrightness(pixels[bottom]) - getBrightness(pixels[top])
        
        // Return gradient magnitude
        return sqrt(gx * gx + gy * gy)
    }
    
    private fun getBrightness(pixel: Int): Float {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }
    
    // Match features between two images
    private fun matchFeatures(
        features1: List<FeaturePoint>,
        features2: List<FeaturePoint>
    ): List<Pair<FeaturePoint, FeaturePoint>> {
        val matches = mutableListOf<Pair<FeaturePoint, FeaturePoint>>()
        
        for (f1 in features1) {
            var bestMatch: FeaturePoint? = null
            var bestDistance = Float.MAX_VALUE
            
            for (f2 in features2) {
                val distance = sqrt((f1.x - f2.x).pow(2) + (f1.y - f2.y).pow(2))
                
                if (distance < bestDistance && distance < 100f) { // Distance threshold
                    bestDistance = distance
                    bestMatch = f2
                }
            }
            
            bestMatch?.let { match ->
                matches.add(Pair(f1, match))
            }
        }
        
        return matches.take(20) // Limit matches
    }
    
    // Calculate blend weights for seamless stitching
    private fun calculateBlendWeights(
        outputWidth: Int,
        outputHeight: Int,
        centerX: Int,
        centerY: Int,
        imageWidth: Int,
        imageHeight: Int
    ): Array<FloatArray> {
        val weights = Array(imageHeight) { FloatArray(imageWidth) }
        
        val falloffDistance = min(imageWidth, imageHeight) / 4f
        
        for (y in 0 until imageHeight) {
            for (x in 0 until imageWidth) {
                // Distance from center
                val dx = x - imageWidth / 2f
                val dy = y - imageHeight / 2f
                val distance = sqrt(dx * dx + dy * dy)
                
                // Calculate weight based on distance from center
                val weight = if (distance < falloffDistance) {
                    1f
                } else {
                    val falloff = (distance - falloffDistance) / falloffDistance
                    max(0f, 1f - falloff)
                }
                
                weights[y][x] = weight
            }
        }
        
        return weights
    }
}