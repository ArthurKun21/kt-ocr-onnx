package com.github.arthurkun.koo

import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@InternalKtOcrONNXApi
public class RecognitionModelManager public constructor(
    private val cachePolicy: RecognitionModelCachePolicy,
    private val isOpen: () -> Boolean = { true },
) {
    @Suppress("UNUSED_PARAMETER")
    public constructor(
        scope: CoroutineScope,
        cachePolicy: RecognitionModelCachePolicy,
        isOpen: () -> Boolean,
    ) : this(cachePolicy, isOpen)

    private val mutex = Mutex()
    private val cachedRecognitions = mutableMapOf<String, PaddleOcrRecognition>()
    private val lifetime = OcrLifetime {
        cachedRecognitions.values.forEach { it.close() }
        cachedRecognitions.clear()
    }

    public suspend fun <T> withRecognition(
        recognitionModel: RecognitionModel,
        block: suspend (PaddleOcrRecognition) -> T,
    ): T = lifetime.withRequest {
        if (!isOpen()) throw OCRClosedException("OCR service is already closed")
        if (cachePolicy == RecognitionModelCachePolicy.LOAD_EACH_TIME) {
            PaddleOcrRecognition(recognitionModel).use { block(it) }
        } else {
            val recognition = mutex.withLock {
                cachedRecognitions.getOrPut(recognitionModel.id) { PaddleOcrRecognition(recognitionModel) }
            }
            block(recognition)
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
