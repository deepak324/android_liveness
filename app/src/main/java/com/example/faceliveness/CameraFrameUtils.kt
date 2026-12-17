package com.example.faceliveness

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

object CameraFrameUtils {

    /**
     * Convert CameraX YUV_420_888 image to an upright ARGB bitmap.
     * The notebook trains on the complete frame resized to 224x224;
     * this app therefore does not apply face detection or face cropping.
     */
    fun imageProxyToUprightBitmap(image: ImageProxy): Bitmap {
        val width = image.width
        val height = image.height

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val yBytes = ByteArray(yBuffer.remaining()).also { yBuffer.get(it) }
        val uBytes = ByteArray(uBuffer.remaining()).also { uBuffer.get(it) }
        val vBytes = ByteArray(vBuffer.remaining()).also { vBuffer.get(it) }

        val pixels = IntArray(width * height)

        for (row in 0 until height) {
            for (col in 0 until width) {
                val yIndex = row * yRowStride + col * yPixelStride

                val chromaRow = row / 2
                val chromaCol = col / 2

                val uIndex = chromaRow * uRowStride + chromaCol * uPixelStride
                val vIndex = chromaRow * vRowStride + chromaCol * vPixelStride

                val y = (yBytes[yIndex].toInt() and 0xFF)
                val u = (uBytes[uIndex].toInt() and 0xFF) - 128
                val v = (vBytes[vIndex].toInt() and 0xFF) - 128

                val y1192 = max(0, y - 16) * 1192
                val r = (y1192 + 1634 * v).coerceIn(0, 262143)
                val g = (y1192 - 833 * v - 400 * u).coerceIn(0, 262143)
                val b = (y1192 + 2066 * u).coerceIn(0, 262143)

                pixels[row * width + col] =
                    (0xFF shl 24) or
                    ((r shl 6) and 0x00FF0000) or
                    ((g shr 2) and 0x0000FF00) or
                    ((b shr 10) and 0x000000FF)
            }
        }

        val rawBitmap = Bitmap.createBitmap(
            pixels,
            width,
            height,
            Bitmap.Config.ARGB_8888
        )

        val rotation = image.imageInfo.rotationDegrees
        if (rotation == 0) return rawBitmap

        val matrix = Matrix().apply {
            postRotate(rotation.toFloat())
        }

        val rotated = Bitmap.createBitmap(
            rawBitmap,
            0,
            0,
            rawBitmap.width,
            rawBitmap.height,
            matrix,
            true
        )
        rawBitmap.recycle()
        return rotated
    }
}
