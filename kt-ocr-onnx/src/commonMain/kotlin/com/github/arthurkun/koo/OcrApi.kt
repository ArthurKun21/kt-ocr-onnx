package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.base.BaseDetectionModel
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.base.BaseRecognitionModel
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

internal val OcrApi.defaultDetector: DetectionModel
    get() = (this as? PaddleOcrService)?.detectionModel ?: BaseDetectionModel

internal val OcrApi.defaultRecognizer: RecognitionModel
    get() = (this as? PaddleOcrService)?.recognitionModel ?: BaseRecognitionModel

@OptIn(InternalKtOcrONNXApi::class)
internal suspend fun OcrApi.readInput(read: () -> ByteArray): ByteArray {
    (this as? PaddleOcrService)?.checkOpen()
    return readOcrInput(read)
}

/**
 * Interface for Optical Character Recognition (OCR) operations.
 *
 * This interface provides methods to perform text detection and recognition on image data
 * provided as [ByteArray], [Source], file path [String], or [Path] instances.
 * Closing a PaddleOCR service rejects new requests immediately. Already admitted OCR requests
 * can finish; the last one releases the cached models. Cancellation belongs to the caller.
 */
public interface OcrApi : AutoCloseable {

    /**
     * Detects text regions in the provided image.
     *
     * @param byteArray The raw image bytes to be processed.
     * @param detectionModel The detection model to use.
     * @return A list of [DetectedResults] describing the detected text regions.
     */
    public suspend fun detectText(
        byteArray: ByteArray,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults>

    /**
     * Recognizes text from a single image, typically a cropped text-line region.
     *
     * @param byteArray The raw image bytes to be recognized.
     * @param recognitionModel The recognition model and dictionary to use.
     * @return A [RecognitionResult] containing the recognized text and confidence score.
     */
    public suspend fun recognizeText(
        byteArray: ByteArray,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult

    /**
     * Detects text regions and recognizes text in each region.
     *
     * @param byteArray The raw image bytes to be processed.
     * @param recognitionModel The recognition model and dictionary to use.
     * @param detectionModel The detection model to use.
     * @return A list of [OcrResult] containing the detected region, recognized text, and score.
     */
    public suspend fun detectAndRecognizeText(
        byteArray: ByteArray,
        recognitionModel: RecognitionModel = defaultRecognizer,
        detectionModel: DetectionModel = defaultDetector,
    ): List<OcrResult>

    /**
     * Detects text regions in the provided image read from a [Source].
     *
     * @param source The [Source] to read image bytes from.
     * @param detectionModel The detection model to use.
     * @return A list of [DetectedResults] describing the detected text regions.
     */
    public suspend fun detectText(
        source: Source,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults> = detectText(readInput { source.readByteArray() }, detectionModel)

    /**
     * Recognizes text from a single image read from a [Source].
     *
     * @param source The [Source] to read image bytes from.
     * @param recognitionModel The recognition model and dictionary to use.
     * @return A [RecognitionResult] containing the recognized text and confidence score.
     */
    public suspend fun recognizeText(
        source: Source,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult = recognizeText(readInput { source.readByteArray() }, recognitionModel)

    /**
     * Detects text regions and recognizes text in each region from a [Source].
     *
     * @param source The [Source] to read image bytes from.
     * @param recognitionModel The recognition model and dictionary to use.
     * @param detectionModel The detection model to use.
     * @return A list of [OcrResult] containing the detected region, recognized text, and score.
     */
    public suspend fun detectAndRecognizeText(
        source: Source,
        recognitionModel: RecognitionModel = defaultRecognizer,
        detectionModel: DetectionModel = defaultDetector,
    ): List<OcrResult> = detectAndRecognizeText(readInput { source.readByteArray() }, recognitionModel, detectionModel)

    /**
     * Detects text regions in the image at the specified file path.
     *
     * @param path The file path string of the image to be processed.
     * @param detectionModel The detection model to use.
     * @return A list of [DetectedResults] describing the detected text regions.
     */
    public suspend fun detectText(
        path: String,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults> = detectText(Path(path), detectionModel)

    /**
     * Recognizes text from the image at the specified file path.
     *
     * @param path The file path string of the image to be recognized.
     * @param recognitionModel The recognition model and dictionary to use.
     * @return A [RecognitionResult] containing the recognized text and confidence score.
     */
    public suspend fun recognizeText(
        path: String,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult = recognizeText(Path(path), recognitionModel)

    /**
     * Detects text regions and recognizes text in each region from the image at the specified file path.
     *
     * @param path The file path string of the image to be processed.
     * @param recognitionModel The recognition model and dictionary to use.
     * @param detectionModel The detection model to use.
     * @return A list of [OcrResult] containing the detected region, recognized text, and score.
     */
    public suspend fun detectAndRecognizeText(
        path: String,
        recognitionModel: RecognitionModel = defaultRecognizer,
        detectionModel: DetectionModel = defaultDetector,
    ): List<OcrResult> = detectAndRecognizeText(Path(path), recognitionModel, detectionModel)

    /**
     * Detects text regions in the image at the specified [Path].
     *
     * @param path The [Path] of the image to be processed.
     * @param detectionModel The detection model to use.
     * @return A list of [DetectedResults] describing the detected text regions.
     */
    public suspend fun detectText(
        path: Path,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults> {
        val bytes = readInput { SystemFileSystem.source(path).buffered().use { it.readByteArray() } }
        return detectText(bytes, detectionModel)
    }

    /**
     * Recognizes text from the image at the specified [Path].
     *
     * @param path The [Path] of the image to be recognized.
     * @param recognitionModel The recognition model and dictionary to use.
     * @return A [RecognitionResult] containing the recognized text and confidence score.
     */
    public suspend fun recognizeText(
        path: Path,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult {
        val bytes = readInput { SystemFileSystem.source(path).buffered().use { it.readByteArray() } }
        return recognizeText(bytes, recognitionModel)
    }

    /**
     * Detects text regions and recognizes text in each region from the image at the specified [Path].
     *
     * @param path The [Path] of the image to be processed.
     * @param recognitionModel The recognition model and dictionary to use.
     * @param detectionModel The detection model to use.
     * @return A list of [OcrResult] containing the detected region, recognized text, and score.
     */
    public suspend fun detectAndRecognizeText(
        path: Path,
        recognitionModel: RecognitionModel = defaultRecognizer,
        detectionModel: DetectionModel = defaultDetector,
    ): List<OcrResult> {
        val bytes = readInput { SystemFileSystem.source(path).buffered().use { it.readByteArray() } }
        return detectAndRecognizeText(bytes, recognitionModel, detectionModel)
    }
}
