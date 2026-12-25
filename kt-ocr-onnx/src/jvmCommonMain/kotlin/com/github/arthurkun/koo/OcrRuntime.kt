package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.imaging.CvImage
import com.github.arthurkun.koo.imaging.NativeMat
import com.github.arthurkun.koo.imaging.withBgrCvImage
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import logcat.logcat

/** One admission covers the entire pipeline, including the gaps between successive crops. */
@OptIn(InternalKtOcrONNXApi::class)
internal class OcrRuntime(
    detectionPolicy: DetectionModelCachePolicy,
    recognitionPolicy: RecognitionModelCachePolicy,
    createDetection: (DetectionModel) -> PaddleOcrDetectionBase,
    private val crop: (NativeMat, DetectedResults) -> NativeMat,
) : AutoCloseable {
    private val detections = DetectionModelManager(detectionPolicy, createDetection = createDetection)
    private val recognitions = RecognitionModelManager(recognitionPolicy)
    private val lifetime = OcrLifetime {
        try {
            detections.closeWhenIdle()
        } finally {
            recognitions.closeWhenIdle()
        }
    }

    fun checkOpen() = lifetime.checkOpen()

    suspend fun <T> withDetection(model: DetectionModel, block: suspend (PaddleOcrDetectionBase) -> T): T =
        lifetime.withRequest { detections.withDetection(model, block) }

    suspend fun <T> withRecognition(model: RecognitionModel, block: suspend (PaddleOcrRecognition) -> T): T =
        lifetime.withRequest { recognitions.withRecognition(model, block) }

    suspend fun detectAndRecognize(
        detectionModel: DetectionModel,
        recognitionModel: RecognitionModel,
        withImage: suspend (suspend (CvImage) -> List<OcrResult>) -> List<OcrResult>,
    ): List<OcrResult> = lifetime.withRequest {
        recognitions.withRecognition(recognitionModel) { recognition ->
            detections.withDetection(detectionModel) { detection ->
                withImage { image ->
                    runDetectAndRecognizePipeline(
                        image = image,
                        detectText = detection::detect,
                        recognizeText = { withBgrCvImage(it, recognition::detectText) },
                        cropFromBox = { crop(image as NativeMat, it) },
                        log = { message -> logcat("PaddleOcrService") { message } },
                    )
                }
            }
        }
    }

    override fun close() = lifetime.close()
}
