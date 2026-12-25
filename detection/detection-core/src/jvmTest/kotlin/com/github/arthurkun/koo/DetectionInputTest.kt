package com.github.arthurkun.koo

import com.github.arthurkun.koo.imaging.NativeMat
import org.bytedeco.javacpp.indexer.UByteIndexer
import org.bytedeco.opencv.global.opencv_core.CV_8UC3
import org.bytedeco.opencv.opencv_core.Mat
import org.bytedeco.opencv.opencv_core.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(InternalKtOcrONNXApi::class)
class DetectionInputTest {
    @Test
    fun normalizationMatchesReferenceForStridedRgbAndFloat() {
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        fun checkPixels(image: NativeMat) {
            val buffer = detectionInput(image, mean, std)
            assertTrue(buffer.isDirect)
            assertEquals(18, buffer.remaining())
            for (y in 0..1) {
                for (x in 0..2) {
                    val reference = image.getPixel(y, x)
                    for (c in 0..2) {
                        val expected = (reference[c].toFloat() / 255f - mean[c]) / std[c]
                        assertEquals(expected, buffer[c * 6 + y * 3 + x])
                    }
                }
            }
        }
        Mat(3, 5, CV_8UC3).use { source ->
            source.createIndexer<UByteIndexer>().use { pixels ->
                for (y in 0L..2L) {
                    for (x in 0L..4L) {
                        for (c in 0L..2L) {
                            pixels.put(y, x, c, (x * 10 + y * 5 + c * 100).toInt())
                        }
                    }
                }
            }
            Rect(1, 1, 3, 2).use { bounds ->
                NativeMat(source.apply(bounds), "roi").use { roi ->
                    assertTrue(!roi.mat.isContinuous())
                    checkPixels(roi)
                    roi.convertToFloat().use { checkPixels(it) }
                }
            }
        }
    }
}
