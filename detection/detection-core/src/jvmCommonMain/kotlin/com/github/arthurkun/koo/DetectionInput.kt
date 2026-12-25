package com.github.arthurkun.koo

import com.github.arthurkun.koo.imaging.CvImage
import com.github.arthurkun.koo.imaging.NativeMat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Owned by one detector. Its mutex spans packing, inference and tensor close. */
internal class DetectionInputBuffer {
    private var storage: FloatBuffer? = null

    fun prepare(width: Int, height: Int): FloatBuffer {
        val pixels = width.toLong() * height
        val stride = CHANNELS * Float.SIZE_BYTES
        if (width <= 0 || height <= 0 || pixels > Int.MAX_VALUE / stride) {
            throw OCRImageProcessingException("Invalid detection size")
        }
        val elements = pixels.toInt() * CHANNELS
        val buffer = storage?.takeIf { it.capacity() >= elements }
            ?: ByteBuffer.allocateDirect(elements * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .also { storage = it }
        // A smaller request overwrites exactly its own region. ORT checks remaining(), including
        // the limit, when wrapping the direct buffer.
        buffer.clear()
        buffer.limit(elements)
        return buffer
    }

    fun release() {
        storage = null
    }
}

/** Read interleaved RGB and write planar RGB directly into the ONNX input buffer. */
@OptIn(InternalKtOcrONNXApi::class)
internal fun DetectionInputBuffer.pack(image: CvImage, mean: FloatArray, std: FloatArray): FloatBuffer {
    val height = image.height
    val width = image.width
    val buffer = prepare(width, height)
    if (image is NativeMat) {
        readRgb(image, buffer, mean, std)
    } else {
        for (y in 0 until height) {
            for (x in 0 until width) {
                val pixel = image.getPixel(y, x)
                for (c in 0 until CHANNELS) {
                    buffer.put(c * width * height + y * width + x, (pixel[c].toFloat() / 255f - mean[c]) / std[c])
                }
            }
        }
    }
    return buffer
}

@OptIn(InternalKtOcrONNXApi::class)
internal expect fun readRgb(image: NativeMat, buffer: FloatBuffer, mean: FloatArray, std: FloatArray)

internal inline fun FloatBuffer.putRgbRow(
    width: Int,
    height: Int,
    y: Int,
    mean: FloatArray,
    std: FloatArray,
    value: (x: Int, channel: Int) -> Float,
) {
    val area = width * height
    for (x in 0 until width) {
        val index = y * width + x
        for (c in 0 until CHANNELS) {
            put(index + area * c, (value(x, c) / 255f - mean[c]) / std[c])
        }
    }
}
