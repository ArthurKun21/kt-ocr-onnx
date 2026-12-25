package com.github.arthurkun.koo

import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.base.BaseRecognitionModel
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

internal val RecognitionApi.defaultRecognizer: RecognitionModel
    get() = (this as? PaddleOcrRecognitionService)?.recognitionModel ?: BaseRecognitionModel

@OptIn(InternalKtOcrONNXApi::class)
internal suspend fun RecognitionApi.readInput(read: () -> ByteArray): ByteArray {
    (this as? PaddleOcrRecognitionService)?.checkOpen()
    return readOcrInput(read)
}

/** Close rejects new requests; admitted recognition releases its resources when it finishes. */
public interface RecognitionApi : AutoCloseable {

    public suspend fun recognizeText(
        byteArray: ByteArray,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult

    public suspend fun recognizeText(
        source: Source,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult = recognizeText(readInput { source.readByteArray() }, recognitionModel)

    public suspend fun recognizeText(
        path: String,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult = recognizeText(Path(path), recognitionModel)

    public suspend fun recognizeText(
        path: Path,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult {
        val bytes = readInput { SystemFileSystem.source(path).buffered().use { it.readByteArray() } }
        return recognizeText(bytes, recognitionModel)
    }
}
