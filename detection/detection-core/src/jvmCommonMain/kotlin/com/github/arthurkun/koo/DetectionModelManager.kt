package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Creates and caches [PaddleOcrDetectionBase] instances per [DetectionModel].
 *
 * [createDetection] is supplied by the platform service because the concrete
 * `PaddleOcrDetection` lives in the platform source sets while this manager is shared.
 */
@InternalKtOcrONNXApi
public class DetectionModelManager public constructor(
    private val cachePolicy: DetectionModelCachePolicy,
    private val isOpen: () -> Boolean = { true },
    private val createDetection: (DetectionModel) -> PaddleOcrDetectionBase,
) {
    @Suppress("UNUSED_PARAMETER")
    public constructor(
        scope: CoroutineScope,
        cachePolicy: DetectionModelCachePolicy,
        isOpen: () -> Boolean,
        createDetection: (DetectionModel) -> PaddleOcrDetectionBase,
    ) : this(cachePolicy, isOpen, createDetection)

    private val mutex = Mutex()
    private val cachedDetections = mutableMapOf<String, PaddleOcrDetectionBase>()
    private val lifetime = OcrLifetime {
        cachedDetections.values.forEach { it.close() }
        cachedDetections.clear()
    }

    public suspend fun <T> withDetection(
        detectionModel: DetectionModel,
        block: suspend (PaddleOcrDetectionBase) -> T,
    ): T = lifetime.withRequest {
        if (!isOpen()) throw OCRClosedException("OCR service is already closed")
        if (cachePolicy == DetectionModelCachePolicy.LOAD_EACH_TIME) {
            createDetection(detectionModel).use { block(it) }
        } else {
            val detection = mutex.withLock {
                cachedDetections.getOrPut(detectionModel.id) { createDetection(detectionModel) }
            }
            block(detection)
        }
    }

    public suspend fun close(): Unit = closeWhenIdle()

    public fun closeWhenIdle(): Unit = lifetime.close()

    public fun checkOpen() {
        lifetime.checkOpen()
        if (!isOpen()) {
            throw OCRClosedException("OCR service is already closed")
        }
    }
}
