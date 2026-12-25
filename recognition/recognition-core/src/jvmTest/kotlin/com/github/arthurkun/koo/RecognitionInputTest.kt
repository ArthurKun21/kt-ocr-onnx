package com.github.arthurkun.koo

import ai.onnxruntime.OrtEnvironment
import com.github.arthurkun.koo.imaging.NativeMat
import org.bytedeco.opencv.global.opencv_core.CV_8UC3
import org.bytedeco.opencv.opencv_core.Mat
import org.bytedeco.opencv.opencv_core.Scalar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@OptIn(InternalKtOcrONNXApi::class)
class RecognitionInputTest {
    @Test
    fun bgrPlanesAndNormalizedPaddingMatchReference() {
        Scalar(0.0, 128.0, 255.0, 0.0).use { bgr ->
            NativeMat(Mat(24, 40, CV_8UC3, bgr), "bgr").use { image ->
                preprocessRecognitionImage(image, OrtEnvironment.getEnvironment()).use { tensor ->
                    assertFalse(tensor.ownsBuffer())
                    val floats = tensor.floatBuffer
                    val expected = floatArrayOf(-1f, (128f / 255f - 0.5f) / 0.5f, 1f)
                    for (c in 0..2) {
                        for (y in 0 until 48) {
                            for (x in 0 until 320) {
                                val value = floats[(c * 48 + y) * 320 + x]
                                assertEquals(if (x < 80) expected[c] else 0f, value)
                            }
                        }
                    }
                }
            }
        }
    }
}
