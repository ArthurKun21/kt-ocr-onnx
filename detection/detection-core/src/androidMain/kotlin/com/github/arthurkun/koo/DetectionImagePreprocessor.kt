package com.github.arthurkun.koo

import com.github.arthurkun.koo.imaging.NativeMat
import org.opencv.core.CvType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

internal actual fun allocateDetectionStorage(elements: Int): DetectionStorage = DetectionStorage(
    ByteBuffer.allocateDirect(elements * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer(),
)

@OptIn(InternalKtOcrONNXApi::class)
internal actual fun readRgb(image: NativeMat, buffer: FloatBuffer, mean: FloatArray, std: FloatArray) {
    val mat = image.mat
    val width = image.width
    val height = image.height
    when (mat.type()) {
        CvType.CV_8UC3 -> {
            val row = ByteArray(width * CHANNELS)
            for (y in 0 until height) {
                mat.get(y, 0, row)
                buffer.putRgbRow(width, height, y, mean, std) { x, c ->
                    (row[x * CHANNELS + c].toInt() and 255).toFloat()
                }
            }
        }

        CvType.CV_32FC3 -> {
            val row = FloatArray(width * CHANNELS)
            for (y in 0 until height) {
                mat.get(y, 0, row)
                buffer.putRgbRow(width, height, y, mean, std) { x, c -> row[x * CHANNELS + c] }
            }
        }

        else -> throw OCRImageProcessingException("Expected an 8-bit or float RGB input")
    }
}
