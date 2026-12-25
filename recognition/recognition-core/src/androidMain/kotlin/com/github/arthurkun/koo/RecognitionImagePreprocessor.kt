package com.github.arthurkun.koo

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import com.github.arthurkun.koo.imaging.CvImage
import com.github.arthurkun.koo.imaging.NativeMat
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

@OptIn(InternalKtOcrONNXApi::class)
internal actual fun preprocessRecognitionImage(inputImage: CvImage, env: OrtEnvironment): OnnxTensor {
    if (inputImage.isEmpty()) {
        throw OCRImageProcessingException("Input image is empty")
    }

    val resizedW = recognitionResizeWidth(inputImage.width, inputImage.height)
    val nativeImage = inputImage as? NativeMat
        ?: throw OCRImageProcessingException("Recognition requires an OpenCV-backed image")

    if (nativeImage.mat.depth() != CvType.CV_8U && nativeImage.mat.depth() != CvType.CV_32F) {
        throw OCRImageProcessingException("Expected an 8-bit or float image")
    }
    val floatImage = Mat()
    return try {
        val resizedImage = Mat()
        try {
            Imgproc.resize(nativeImage.mat, resizedImage, Size(resizedW.toDouble(), TARGET_HEIGHT.toDouble()))
            when (resizedImage.channels()) {
                1 -> Imgproc.cvtColor(resizedImage, resizedImage, Imgproc.COLOR_GRAY2BGR)
                3 -> Unit
                4 -> Imgproc.cvtColor(resizedImage, resizedImage, Imgproc.COLOR_BGRA2BGR)
                else -> throw OCRImageProcessingException("Expected a grayscale, BGR or BGRA image")
            }
            resizedImage.convertTo(floatImage, CvType.CV_32FC3)
        } finally {
            resizedImage.release()
        }

        recognitionTensor(env) { buffer ->
            val row = FloatArray(resizedW * CHANNELS)
            for (y in 0 until TARGET_HEIGHT) {
                floatImage.get(y, 0, row)
                buffer.putRecognitionRow(y, resizedW) { x, c -> row[x * CHANNELS + c] }
            }
        }
    } finally {
        floatImage.release()
    }
}
