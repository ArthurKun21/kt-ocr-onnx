package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.base.BaseDetectionModel
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.base.BaseRecognitionModel

internal object InvalidDetector : DetectionModel by BaseDetectionModel {
    override val id: String = "invalid-detector"

    override suspend fun loadModelBytes(): ByteArray = byteArrayOf(1, 2, 3)
}

internal object InvalidRecognizer : RecognitionModel by BaseRecognitionModel {
    override val id: String = "invalid-recognizer"

    override suspend fun loadModelBytes(): ByteArray = byteArrayOf(1, 2, 3)
}
