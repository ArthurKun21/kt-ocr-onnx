package com.github.arthurkun.koo

import com.github.arthurkun.koo.imaging.NativeMat
import org.bytedeco.javacpp.PointerScope
import org.bytedeco.javacpp.indexer.UByteIndexer
import org.bytedeco.opencv.global.opencv_core.CV_8UC3
import org.bytedeco.opencv.opencv_core.Mat
import org.bytedeco.opencv.opencv_core.Rect
import java.nio.FloatBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(InternalKtOcrONNXApi::class)
class DetectionInputTest {
    @Test
    fun storageIsReusedWithTheExactTensorLimitAndReleasedOnClose() {
        DetectionInputBuffer().use { input ->
            val large = PointerScope().use { input.prepare(128, 128) }
            large.position(100)
            val small = input.prepare(32, 64)
            assertSame(large, small)
            assertEquals(0, small.position())
            assertEquals(32 * 64 * 3, small.remaining())
            small.put(0, 0.75f)
            assertEquals(0.75f, large[0])
            assertEquals(128 * 128 * 3, input.prepare(128, 128).remaining())
        }
    }

    @Test
    fun growthAndFailedReplacementCloseThePreviousOwnerExactlyOnce() {
        val events = mutableListOf<String>()
        val input = DetectionInputBuffer { size ->
            events.add("allocate $size")
            if (size == 48) error("simulated allocation failure")
            DetectionStorage(FloatBuffer.allocate(size)) { events.add("free $size") }
        }
        input.prepare(1, 1)
        input.prepare(2, 2)
        input.prepare(1, 1)
        assertFailsWith<IllegalStateException> { input.prepare(4, 4) }
        input.prepare(1, 1)
        input.close()
        input.close()
        assertEquals(
            listOf("allocate 3", "free 3", "allocate 12", "free 12", "allocate 48", "allocate 3", "free 3"),
            events,
        )
    }

    @Test
    fun normalizationMatchesReferenceForStridedRgbAndFloat() {
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        fun checkPixels(image: NativeMat) {
            DetectionInputBuffer().use { input ->
                val buffer = input.pack(image, mean, std)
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
