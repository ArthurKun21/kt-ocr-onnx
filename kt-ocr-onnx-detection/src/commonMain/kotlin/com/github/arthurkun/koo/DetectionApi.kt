package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.base.BaseDetectionModel
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

internal val DetectionApi.defaultDetector: DetectionModel
    get() = (this as? PaddleOcrDetectionService)?.detectionModel ?: BaseDetectionModel

@OptIn(InternalKtOcrONNXApi::class)
internal suspend fun DetectionApi.readInput(read: () -> ByteArray): ByteArray {
    (this as? PaddleOcrDetectionService)?.checkOpen()
    return readOcrInput(read)
}

/** Close rejects new requests; admitted detection releases its resources when it finishes. */
public interface DetectionApi : AutoCloseable {

    public suspend fun detectText(
        byteArray: ByteArray,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults>

    public suspend fun detectText(
        source: Source,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults> = detectText(readInput { source.readByteArray() }, detectionModel)

    public suspend fun detectText(
        path: String,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults> = detectText(Path(path), detectionModel)

    public suspend fun detectText(
        path: Path,
        detectionModel: DetectionModel = defaultDetector,
    ): List<DetectedResults> {
        val bytes = readInput { SystemFileSystem.source(path).buffered().use { it.readByteArray() } }
        return detectText(bytes, detectionModel)
    }
}
