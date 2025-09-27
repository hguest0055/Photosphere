// camera/SensorManager.kt
package com.photosphere.camera.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager as AndroidSensorManager
import kotlin.math.*

class SensorManager(context: Context) : SensorEventListener {
    
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as AndroidSensorManager
    private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    
    private val accelerometerReading = FloatArray(3)
    private val magnetometerReading = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    
    private var onOrientationChanged: ((OrientationData) -> Unit)? = null
    private var isListening = false
    
    data class OrientationData(
        val azimuth: Float,    // Rotation around Z-axis (compass heading)
        val pitch: Float,     // Rotation around X-axis (tilt forward/backward)
        val roll: Float       // Rotation around Y-axis (tilt left/right)
    ) {
        // Convert to degrees for easier understanding
        val azimuthDegrees: Float get() = Math.toDegrees(azimuth.toDouble()).toFloat()
        val pitchDegrees: Float get() = Math.toDegrees(pitch.toDouble()).toFloat()
        val rollDegrees: Float get() = Math.toDegrees(roll.toDouble()).toFloat()
        
        // Normalize azimuth to 0-360 degrees
        val azimuthDegreesNormalized: Float get() {
            var degrees = azimuthDegrees
            if (degrees < 0) degrees += 360f
            return degrees
        }
    }
    
    fun startListening(onOrientationChanged: (OrientationData) -> Unit) {
        if (isListening) return
        
        this.onOrientationChanged = onOrientationChanged
        
        accelerometer?.let {
            sensorManager.registerListener(this, it, AndroidSensorManager.SENSOR_DELAY_UI)
        }
        
        magnetometer?.let {
            sensorManager.registerListener(this, it, AndroidSensorManager.SENSOR_DELAY_UI)
        }
        
        gyroscope?.let {
            sensorManager.registerListener(this, it, AndroidSensorManager.SENSOR_DELAY_UI)
        }
        
        isListening = true
    }
    
    fun stopListening() {
        if (!isListening) return
        
        sensorManager.unregisterListener(this)
        onOrientationChanged = null
        isListening = false
    }
    
    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelerometerReading, 0, accelerometerReading.size)
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magnetometerReading, 0, magnetometerReading.size)
            }
        }
        
        updateOrientationAngles()
    }
    
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Handle accuracy changes if needed
    }
    
    private fun updateOrientationAngles() {
        // Update rotation matrix, which is needed to update orientation angles.
        val success = AndroidSensorManager.getRotationMatrix(
            rotationMatrix,
            null,
            accelerometerReading,
            magnetometerReading
        )
        
        if (success) {
            // Get the three orientation angles from the rotation matrix
            AndroidSensorManager.getOrientation(rotationMatrix, orientationAngles)
            
            val orientationData = OrientationData(
                azimuth = orientationAngles[0],
                pitch = orientationAngles[1],
                roll = orientationAngles[2]
            )
            
            onOrientationChanged?.invoke(orientationData)
        }
    }
    
    // Helper methods for photo sphere capture guidance
    fun getRecommendedCapturePositions(totalImages: Int = 24): List<CapturePosition> {
        val positions = mutableListOf<CapturePosition>()
        
        // Calculate positions for a systematic photo sphere capture
        // This creates a grid pattern covering the full sphere
        
        val elevationLevels = 4 // Number of elevation rings
        val azimuthSteps = totalImages / elevationLevels
        
        for (elevationIndex in 0 until elevationLevels) {
            val elevation = when (elevationIndex) {
                0 -> -60f // Bottom ring
                1 -> -20f // Lower ring
                2 -> 20f  // Upper ring
                3 -> 60f  // Top ring
                else -> 0f
            }
            
            for (azimuthIndex in 0 until azimuthSteps) {
                val azimuth = (azimuthIndex * 360f / azimuthSteps)
                positions.add(CapturePosition(azimuth, elevation))
            }
        }
        
        return positions
    }
    
    data class CapturePosition(
        val azimuth: Float,   // Horizontal angle (0-360 degrees)
        val elevation: Float  // Vertical angle (-90 to 90 degrees)
    ) {
        // Calculate angular distance to another position
        fun distanceTo(other: CapturePosition): Float {
            val azimuthDiff = abs(azimuth - other.azimuth).let { 
                if (it > 180f) 360f - it else it 
            }
            val elevationDiff = abs(elevation - other.elevation)
            return sqrt(azimuthDiff * azimuthDiff + elevationDiff * elevationDiff)
        }
        
        // Check if current orientation is close to this target position
        fun isCloseToOrientation(orientation: OrientationData, threshold: Float = 15f): Boolean {
            val currentAzimuth = orientation.azimuthDegreesNormalized
            val currentElevation = -orientation.pitchDegrees // Invert pitch for elevation
            
            val targetPosition = CapturePosition(currentAzimuth, currentElevation)
            return distanceTo(targetPosition) < threshold
        }
    }
    
    fun findNearestCapturePosition(
        currentOrientation: OrientationData,
        targetPositions: List<CapturePosition>
    ): CapturePosition? {
        val currentAzimuth = currentOrientation.azimuthDegreesNormalized
        val currentElevation = -currentOrientation.pitchDegrees
        val currentPosition = CapturePosition(currentAzimuth, currentElevation)
        
        return targetPositions.minByOrNull { it.distanceTo(currentPosition) }
    }
}