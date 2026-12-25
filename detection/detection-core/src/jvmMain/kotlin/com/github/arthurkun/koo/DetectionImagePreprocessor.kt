package com.github.arthurkun.koo

import com.github.arthurkun.koo.imaging.NativeMat
import org.bytedeco.javacpp.indexer.FloatIndexer
import org.bytedeco.javacpp.indexer.UByteIndexer
import org.bytedeco.opencv.global.opencv_core.CV_32FC3
import org.bytedeco.opencv.global.opencv_core.CV_8UC3
import java.nio.FloatBuffer

@OptIn(InternalKtOcrONNXApi::class)
internal actual fun readRgb(image: NativeMat, buffer: FloatBuffer, mean: FloatArray, std: FloatArray) {
    val mat = image.mat
    val width = image.width
    val height = image.height
    when (mat.type()) {
        CV_8UC3 -> mat.createIndexer<UByteIndexer>().use { pixels ->
            for (y in 0 until height) {
                buffer.putRgbRow(width, height, y, mean, std) { x, c ->
                    pixels.get(y.toLong(), x.toLong(), c.toLong()).toFloat()
                }
            }
        }

        CV_32FC3 -> mat.createIndexer<FloatIndexer>().use { pixels ->
            for (y in 0 until height) {
                buffer.putRgbRow(width, height, y, mean, std) { x, c ->
                    pixels.get(y.toLong(), x.toLong(), c.toLong())
                }
            }
        }

        else -> throw OCRImageProcessingException("Expected an 8-bit or float RGB input")
    }
}
