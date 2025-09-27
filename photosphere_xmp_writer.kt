// processing/XMPMetadataWriter.kt
package com.photosphere.camera.processing

import android.graphics.BitmapFactory
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

class XMPMetadataWriter {
    
    data class PhotoSphereMetadata(
        val projectionType: String = "equirectangular",
        val usePanoramaViewer: Boolean = true,
        val stitchingSoftware: String = "PhotoSphere Camera App",
        val croppedAreaImageWidthPixels: Int? = null,
        val croppedAreaImageHeightPixels: Int? = null,
        val fullPanoWidthPixels: Int? = null,
        val fullPanoHeightPixels: Int? = null,
        val croppedAreaLeftPixels: Int = 0,
        val croppedAreaTopPixels: Int = 0,
        val poseHeadingDegrees: Double = 0.0,
        val posePitchDegrees: Double = 0.0,
        val poseRollDegrees: Double = 0.0,
        val initialViewHeadingDegrees: Double = 0.0,
        val initialViewPitchDegrees: Double = 0.0,
        val initialViewRollDegrees: Double = 0.0,
        val initialHorizontalFovDegrees: Double = 75.0,
        val initialVerticalFovDegrees: Double = 50.0
    )
    
    fun addPhotoSphereMetadata(
        sourceImagePath: String,
        targetImagePath: String,
        metadata: PhotoSphereMetadata
    ): Boolean {
        return try {
            // Get image dimensions if not provided
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceImagePath, options)
            
            val imageWidth = options.outWidth
            val imageHeight = options.outHeight
            
            val finalMetadata = metadata.copy(
                croppedAreaImageWidthPixels = metadata.croppedAreaImageWidthPixels ?: imageWidth,
                croppedAreaImageHeightPixels = metadata.croppedAreaImageHeightPixels ?: imageHeight,
                fullPanoWidthPixels = metadata.fullPanoWidthPixels ?: imageWidth,
                fullPanoHeightPixels = metadata.fullPanoHeightPixels ?: imageHeight
            )
            
            // Read source image
            val sourceBytes = File(sourceImagePath).readBytes()
            
            // Create XMP packet
            val xmpPacket = createXMPPacket(finalMetadata)
            
            // Insert XMP into JPEG
            insertXMPIntoJPEG(sourceBytes, xmpPacket, targetImagePath)
            
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    private fun createXMPPacket(metadata: PhotoSphereMetadata): ByteArray {
        val xmpContent = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Adobe XMP Core 5.1.0-jc003\">\n")
            append("  <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n")
            append("    <rdf:Description rdf:about=\"\"\n")
            append("        xmlns:GPano=\"http://ns.google.com/photos/1.0/panorama/\">\n")
            
            // Required GPano fields for Photo Sphere
            append("      <GPano:ProjectionType>${metadata.projectionType}</GPano:ProjectionType>\n")
            append("      <GPano:UsePanoramaViewer>${metadata.usePanoramaViewer}</GPano:UsePanoramaViewer>\n")
            append("      <GPano:StitchingSoftware>${metadata.stitchingSoftware}</GPano:StitchingSoftware>\n")
            
            // Image dimensions
            append("      <GPano:CroppedAreaImageWidthPixels>${metadata.croppedAreaImageWidthPixels}</GPano:CroppedAreaImageWidthPixels>\n")
            append("      <GPano:CroppedAreaImageHeightPixels>${metadata.croppedAreaImageHeightPixels}</GPano:CroppedAreaImageHeightPixels>\n")
            append("      <GPano:FullPanoWidthPixels>${metadata.fullPanoWidthPixels}</GPano:FullPanoWidthPixels>\n")
            append("      <GPano:FullPanoHeightPixels>${metadata.fullPanoHeightPixels}</GPano:FullPanoHeightPixels>\n")
            append("      <GPano:CroppedAreaLeftPixels>${metadata.croppedAreaLeftPixels}</GPano:CroppedAreaLeftPixels>\n")
            append("      <GPano:CroppedAreaTopPixels>${metadata.croppedAreaTopPixels}</GPano:CroppedAreaTopPixels>\n")
            
            // Pose information
            append("      <GPano:PoseHeadingDegrees>${metadata.poseHeadingDegrees}</GPano:PoseHeadingDegrees>\n")
            append("      <GPano:PosePitchDegrees>${metadata.posePitchDegrees}</GPano:PosePitchDegrees>\n")
            append("      <GPano:PoseRollDegrees>${metadata.poseRollDegrees}</GPano:PoseRollDegrees>\n")
            
            // Initial view
            append("      <GPano:InitialViewHeadingDegrees>${metadata.initialViewHeadingDegrees}</GPano:InitialViewHeadingDegrees>\n")
            append("      <GPano:InitialViewPitchDegrees>${metadata.initialViewPitchDegrees}</GPano:InitialViewPitchDegrees>\n")
            append("      <GPano:InitialViewRollDegrees>${metadata.initialViewRollDegrees}</GPano:InitialViewRollDegrees>\n")
            append("      <GPano:InitialHorizontalFOVDegrees>${metadata.initialHorizontalFovDegrees}</GPano:InitialHorizontalFOVDegrees>\n")
            append("      <GPano:InitialVerticalFOVDegrees>${metadata.initialVerticalFovDegrees}</GPano:InitialVerticalFOVDegrees>\n")
            
            append("    </rdf:Description>\n")
            append("  </rdf:RDF>\n")
            append("</x:xmpmeta>\n")
        }
        
        // Pad XMP to required size (XMP packets should be padded to 4KB boundaries)
        val paddingSize = 4096 - (xmpContent.length % 4096)
        val padding = " ".repeat(paddingSize - 20) // Leave space for closing tags
        
        val paddedXmp = xmpContent.replace("</x:xmpmeta>", "$padding\n</x:xmpmeta>")
        
        return paddedXmp.toByteArray(Charsets.UTF_8)
    }
    
    private fun insertXMPIntoJPEG(sourceBytes: ByteArray, xmpPacket: ByteArray, targetPath: String): Boolean {
        return try {
            val output = ByteArrayOutputStream()
            var position = 0
            
            // Copy SOI (Start of Image) marker
            if (sourceBytes[0] != 0xFF.toByte() || sourceBytes[1] != 0xD8.toByte()) {
                throw IllegalArgumentException("Not a valid JPEG file")
            }
            
            output.write(sourceBytes[0].toInt())
            output.write(sourceBytes[1].toInt())
            position = 2
            
            // Find APP1 marker or first segment after SOI to insert XMP
            var xmpInserted = false
            
            while (position < sourceBytes.size - 1) {
                val marker1 = sourceBytes[position].toUByte().toInt()
                val marker2 = sourceBytes[position + 1].toUByte().toInt()
                
                if (marker1 != 0xFF) {
                    // Invalid JPEG structure
                    break
                }
                
                // If we haven't inserted XMP yet and we're at a good position, insert it
                if (!xmpInserted && (marker2 == 0xE0 || marker2 == 0xE1 || marker2 == 0xDB)) {
                    // Insert XMP APP1 segment
                    writeXMPSegment(output, xmpPacket)
                    xmpInserted = true
                }
                
                // Copy current segment
                output.write(marker1)
                output.write(marker2)
                position += 2
                
                // Handle segment length
                if (marker2 in 0xE0..0xEF || marker2 in 0xC0..0xDF) {
                    if (position + 1 >= sourceBytes.size) break
                    
                    val lengthHigh = sourceBytes[position].toUByte().toInt()
                    val lengthLow = sourceBytes[position + 1].toUByte().toInt()
                    val segmentLength = (lengthHigh shl 8) or lengthLow
                    
                    // Copy segment length and data
                    for (i in 0 until segmentLength) {
                        if (position + i < sourceBytes.size) {
                            output.write(sourceBytes[position + i].toUByte().toInt())
                        }
                    }
                    position += segmentLength
                } else if (marker2 == 0xDA) {
                    // Start of Scan - copy rest of file
                    for (i in position until sourceBytes.size) {
                        output.write(sourceBytes[i].toUByte().toInt())
                    }
                    break
                }
            }
            
            // If XMP wasn't inserted yet, something went wrong
            if (!xmpInserted) {
                return false
            }
            
            // Write to target file
            File(targetPath).writeBytes(output.toByteArray())
            true
            
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    private fun writeXMPSegment(output: ByteArrayOutputStream, xmpPacket: ByteArray) {
        val xmpNamespace = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.UTF_8)
        val segmentLength = 2 + xmpNamespace.size + xmpPacket.size
        
        // APP1 marker
        output.write(0xFF)
        output.write(0xE1)
        
        // Segment length (big-endian)
        output.write((segmentLength shr 8) and 0xFF)
        output.write(segmentLength and 0xFF)
        
        // XMP namespace identifier
        output.write(xmpNamespace)
        
        // XMP packet
        output.write(xmpPacket)
    }
    
    // Utility function to read existing XMP from JPEG (for verification)
    fun readXMPFromJPEG(imagePath: String): String? {
        return try {
            val bytes = File(imagePath).readBytes()
            var position = 2 // Skip SOI marker
            
            while (position < bytes.size - 1) {
                val marker1 = bytes[position].toUByte().toInt()
                val marker2 = bytes[position + 1].toUByte().toInt()
                
                if (marker1 != 0xFF) break
                
                position += 2
                
                if (marker2 == 0xE1) { // APP1 segment
                    val lengthHigh = bytes[position].toUByte().toInt()
                    val lengthLow = bytes[position + 1].toUByte().toInt()
                    val segmentLength = (lengthHigh shl 8) or lengthLow
                    
                    position += 2
                    
                    // Check if this is XMP data
                    val namespaceCheck = "http://ns.adobe.com/xap/1.0/"
                    val segmentData = bytes.sliceArray(position until position + segmentLength - 2)
                    val dataString = String(segmentData, Charsets.UTF_8)
                    
                    if (dataString.startsWith(namespaceCheck)) {
                        return dataString.substring(namespaceCheck.length + 1) // +1 for null terminator
                    }
                    
                    position += segmentLength - 2
                } else if (marker2 in 0xE0..0xEF || marker2 in 0xC0..0xDF) {
                    val lengthHigh = bytes[position].toUByte().toInt()
                    val lengthLow = bytes[position + 1].toUByte().toInt()
                    val segmentLength = (lengthHigh shl 8) or lengthLow
                    position += segmentLength
                } else if (marker2 == 0xDA) {
                    break // Start of scan data
                }
            }
            
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}