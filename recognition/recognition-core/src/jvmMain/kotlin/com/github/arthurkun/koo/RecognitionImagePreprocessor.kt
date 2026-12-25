package com.github.arthurkun.koo

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import com.github.arthurkun.koo.imaging.CvImage
import com.github.arthurkun.koo.imaging.NativeMat
import org.bytedeco.javacpp.indexer.FloatIndexer
import org.bytedeco.opencv.global.opencv_core.CV_32F
import org.bytedeco.opencv.global.opencv_core.CV_32FC3
import org.bytedeco.opencv.global.opencv_core.CV_8U
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGRA2BGR
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_GRAY2BGR
import org.bytedeco.opencv.global.opencv_imgproc.cvtColor
import org.bytedeco.opencv.global.opencv_imgproc.resize
import org.bytedeco.opencv.opencv_core.Mat
import org.bytedeco.opencv.opencv_core.Size

@OptIn(InternalKtOcrONNXApi::class)
internal actual fun preprocessRecognitionImage(inputImage: CvImage, env: OrtEnvironment): OnnxTensor {
    if (inputImage.isEmpty()) {
        throw OCRImageProcessingException("Input image is empty")
    }

    val resizedW = recognitionResizeWidth(inputImage.width, inputImage.height)
    val nativeImage = inputImage as? NativeMat
        ?: throw OCRImageProcessingException("Recognition requires an OpenCV-backed image")

    if (nativeImage.mat.depth() != CV_8U && nativeImage.mat.depth() != CV_32F) {
        throw OCRImageProcessingException("Expected an 8-bit or float image")
    }
    return Mat().use { floatImage ->
        Mat().use { resizedImage ->
            Size(resizedW, TARGET_HEIGHT).use { size -> resize(nativeImage.mat, resizedImage, size) }
            when (resizedImage.channels()) {
                1 -> cvtColor(resizedImage, resizedImage, COLOR_GRAY2BGR)
                3 -> Unit
                4 -> cvtColor(resizedImage, resizedImage, COLOR_BGRA2BGR)
                else -> throw OCRImageProcessingException("Expected a grayscale, BGR or BGRA image")
            }
            resizedImage.convertTo(floatImage, CV_32FC3)
        }

        recognitionTensor(env) { buffer ->
            floatImage.createIndexer<FloatIndexer>().use { indexer ->
                for (y in 0 until TARGET_HEIGHT) {
                    buffer.putRecognitionRow(y, resizedW) { x, c ->
                        indexer.get(y.toLong(), x.toLong(), c.toLong())
                    }
                }
            }
        }
    }
}
