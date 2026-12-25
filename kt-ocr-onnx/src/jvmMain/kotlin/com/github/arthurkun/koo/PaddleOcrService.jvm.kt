package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.detection.base.BaseDetectionModel
import com.github.arthurkun.koo.imaging.NativeMat
import com.github.arthurkun.koo.imaging.cropPerspective
import com.github.arthurkun.koo.imaging.withCvImageFromByteArray
import com.github.arthurkun.koo.imaging.withCvImageFromMat
import com.github.arthurkun.koo.imaging.withRgbCvImageFromByteArray
import com.github.arthurkun.koo.imaging.withRgbCvImageFromMat
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import com.github.arthurkun.koo.recognition.base.BaseRecognitionModel
import org.bytedeco.opencv.opencv_core.Mat

/**
 * JVM OCR Service that combines [PaddleOcrDetection] and [PaddleOcrRecognition]
 * to perform full text detection and recognition.
 *
 * This service acts as the public entry point for OCR operations, delegating
 * the actual detection and recognition work to the respective engines.
 */
@OptIn(InternalKtOcrONNXApi::class)
public actual class PaddleOcrService public constructor(
    internal actual val recognitionModel: RecognitionModel = BaseRecognitionModel,
    private val recognitionModelCachePolicy: RecognitionModelCachePolicy = RecognitionModelCachePolicy.KEEP_IN_MEMORY,
    internal actual val detectionModel: DetectionModel = BaseDetectionModel,
    private val detectionModelCachePolicy: DetectionModelCachePolicy = DetectionModelCachePolicy.KEEP_IN_MEMORY,
) : JvmOcrApi {

    private val runtime = OcrRuntime(
        detectionModelCachePolicy,
        recognitionModelCachePolicy,
        ::PaddleOcrDetection,
        NativeMat::cropPerspective,
    )

    internal actual fun checkOpen(): Unit = runtime.checkOpen()

    actual override suspend fun detectText(
        byteArray: ByteArray,
        detectionModel: DetectionModel,
    ): List<DetectedResults> {
        return runtime.withDetection(detectionModel) { detection ->
            withRgbCvImageFromByteArray(byteArray, block = detection::detect)
        }
    }

    actual override suspend fun recognizeText(
        byteArray: ByteArray,
        recognitionModel: RecognitionModel,
    ): RecognitionResult {
        return runtime.withRecognition(recognitionModel) { recognition ->
            withCvImageFromByteArray(byteArray, block = recognition::detectText)
        }
    }

    actual override suspend fun detectAndRecognizeText(
        byteArray: ByteArray,
        recognitionModel: RecognitionModel,
        detectionModel: DetectionModel,
    ): List<OcrResult> {
        return runtime.detectAndRecognize(detectionModel, recognitionModel) { process ->
            withRgbCvImageFromByteArray(byteArray, block = process)
        }
    }

    public suspend fun detectText(mat: Mat): List<DetectedResults> = detectText(mat, detectionModel)

    override suspend fun detectText(
        mat: Mat,
        detectionModel: DetectionModel,
    ): List<DetectedResults> {
        return runtime.withDetection(detectionModel) { detection ->
            withRgbCvImageFromMat(mat, block = detection::detect)
        }
    }

    public suspend fun recognizeText(mat: Mat): RecognitionResult {
        return recognizeText(mat, recognitionModel)
    }

    override suspend fun recognizeText(
        mat: Mat,
        recognitionModel: RecognitionModel,
    ): RecognitionResult {
        return runtime.withRecognition(recognitionModel) { recognition ->
            withCvImageFromMat(mat, block = recognition::detectText)
        }
    }

    public suspend fun detectAndRecognizeText(mat: Mat): List<OcrResult> {
        return detectAndRecognizeText(mat, recognitionModel, detectionModel)
    }

    override suspend fun detectAndRecognizeText(
        mat: Mat,
        recognitionModel: RecognitionModel,
        detectionModel: DetectionModel,
    ): List<OcrResult> {
        return runtime.detectAndRecognize(detectionModel, recognitionModel) { process ->
            withRgbCvImageFromMat(mat, block = process)
        }
    }

    actual override fun close(): Unit = runtime.close()
}
