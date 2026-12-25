package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy

/** One admission covers the entire pipeline, including the gaps between successive crops. */
@OptIn(InternalKtOcrONNXApi::class)
internal class OcrRuntime(
    detectionPolicy: DetectionModelCachePolicy,
    recognitionPolicy: RecognitionModelCachePolicy,
    createDetection: (DetectionModel) -> PaddleOcrDetectionBase,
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

    suspend fun <T> withBoth(
        detectionModel: DetectionModel,
        recognitionModel: RecognitionModel,
        block: suspend (PaddleOcrDetectionBase, PaddleOcrRecognition) -> T,
    ): T = lifetime.withRequest {
        recognitions.withRecognition(recognitionModel) { recognition ->
            detections.withDetection(detectionModel) { detection ->
                block(detection, recognition)
            }
        }
    }

    override fun close() = lifetime.close()
}
