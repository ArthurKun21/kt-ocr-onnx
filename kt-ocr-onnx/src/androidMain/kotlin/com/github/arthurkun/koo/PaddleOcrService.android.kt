package com.github.arthurkun.koo

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.detection.base.BaseDetectionModel
import com.github.arthurkun.koo.imaging.NativeMat
import com.github.arthurkun.koo.imaging.cropPerspective
import com.github.arthurkun.koo.imaging.initializeOpenCvRuntime
import com.github.arthurkun.koo.imaging.withBgrCvImageFromBitmap
import com.github.arthurkun.koo.imaging.withCvImageFromByteArray
import com.github.arthurkun.koo.imaging.withCvImageFromMat
import com.github.arthurkun.koo.imaging.withRgbCvImageFromBitmap
import com.github.arthurkun.koo.imaging.withRgbCvImageFromByteArray
import com.github.arthurkun.koo.imaging.withRgbCvImageFromMat
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import com.github.arthurkun.koo.recognition.base.BaseRecognitionModel
import org.opencv.core.Mat

/**
 * OCR Service that combines [PaddleOcrDetection] and [PaddleOcrRecognition]
 * to perform full text detection and recognition.
 *
 * This service acts as the public entry point for OCR operations, handling
 * Android-specific concerns like [Bitmap] and [Uri] conversion while delegating
 * the actual detection and recognition work to the respective engines.
 */
@OptIn(InternalKtOcrONNXApi::class)
public actual class PaddleOcrService public constructor(
    platformContext: Context,
    internal actual val recognitionModel: RecognitionModel = BaseRecognitionModel,
    private val recognitionModelCachePolicy: RecognitionModelCachePolicy = RecognitionModelCachePolicy.KEEP_IN_MEMORY,
    internal actual val detectionModel: DetectionModel = BaseDetectionModel,
    private val detectionModelCachePolicy: DetectionModelCachePolicy = DetectionModelCachePolicy.KEEP_IN_MEMORY,
) : AndroidOcrApi {

    init {
        initializeOpenCvRuntime()
    }

    private val context: Context = platformContext.applicationContext ?: platformContext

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

    public suspend fun detectText(bitmap: Bitmap): List<DetectedResults> = detectText(bitmap, detectionModel)

    override suspend fun detectText(
        bitmap: Bitmap,
        detectionModel: DetectionModel,
    ): List<DetectedResults> {
        return runtime.withDetection(detectionModel) { detection ->
            withRgbCvImageFromBitmap(bitmap, block = detection::detect)
        }
    }

    public suspend fun recognizeText(bitmap: Bitmap): RecognitionResult {
        return recognizeText(bitmap, recognitionModel)
    }

    override suspend fun recognizeText(
        bitmap: Bitmap,
        recognitionModel: RecognitionModel,
    ): RecognitionResult {
        return runtime.withRecognition(recognitionModel) { recognition ->
            withBgrCvImageFromBitmap(bitmap, block = recognition::detectText)
        }
    }

    public suspend fun detectAndRecognizeText(bitmap: Bitmap): List<OcrResult> {
        return detectAndRecognizeText(bitmap, recognitionModel, detectionModel)
    }

    override suspend fun detectAndRecognizeText(
        bitmap: Bitmap,
        recognitionModel: RecognitionModel,
        detectionModel: DetectionModel,
    ): List<OcrResult> {
        return runtime.detectAndRecognize(detectionModel, recognitionModel) { process ->
            withRgbCvImageFromBitmap(bitmap, block = process)
        }
    }

    public suspend fun detectText(uri: Uri): List<DetectedResults> = detectText(uri, detectionModel)

    override suspend fun detectText(
        uri: Uri,
        detectionModel: DetectionModel,
    ): List<DetectedResults> {
        return detectText(readUriBytes(uri), detectionModel)
    }

    public suspend fun recognizeText(uri: Uri): RecognitionResult {
        return recognizeText(uri, recognitionModel)
    }

    override suspend fun recognizeText(
        uri: Uri,
        recognitionModel: RecognitionModel,
    ): RecognitionResult {
        return recognizeText(readUriBytes(uri), recognitionModel)
    }

    public suspend fun detectAndRecognizeText(uri: Uri): List<OcrResult> {
        return detectAndRecognizeText(uri, recognitionModel, detectionModel)
    }

    override suspend fun detectAndRecognizeText(
        uri: Uri,
        recognitionModel: RecognitionModel,
        detectionModel: DetectionModel,
    ): List<OcrResult> {
        return detectAndRecognizeText(readUriBytes(uri), recognitionModel, detectionModel)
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

    private suspend fun readUriBytes(uri: Uri): ByteArray = readInput {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw OCRIOException("Failed to open image URI")
    }

    actual override fun close(): Unit = runtime.close()
}
