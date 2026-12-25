package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.recognition.RecognitionModel
import org.bytedeco.opencv.opencv_core.Mat

/**
 * JVM-specific extension of [OcrApi] providing bytedeco OpenCV [Mat] overloads
 * for OCR operations.
 */
public interface JvmOcrApi : OcrApi {

    /**
     * Detects text regions in the provided bytedeco OpenCV [mat].
     *
     * @param mat The bytedeco OpenCV Mat image to detect text regions in.
     * @param detectionModel The detection model to use.
     * @return A list of [DetectedResults] describing the detected text regions.
     */
    public suspend fun detectText(
        mat: Mat,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults>

    /**
     * Recognizes text from the provided bytedeco OpenCV [mat].
     *
     * @param mat The bytedeco OpenCV Mat image to recognize text from.
     * @param recognitionModel The recognition model and dictionary to use.
     * @return A [RecognitionResult] containing the recognized text and confidence score.
     */
    public suspend fun recognizeText(
        mat: Mat,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult

    /**
     * Detects text regions and recognizes text in each region of the provided bytedeco OpenCV [mat].
     *
     * @param mat The bytedeco OpenCV Mat image to perform full OCR on.
     * @param recognitionModel The recognition model and dictionary to use.
     * @param detectionModel The detection model to use.
     * @return A list of [OcrResult] containing the detected region, recognized text, and score.
     */
    public suspend fun detectAndRecognizeText(
        mat: Mat,
        recognitionModel: RecognitionModel = defaultRecognizer,
        detectionModel: DetectionModel = defaultDetector,
    ): List<OcrResult>
}
