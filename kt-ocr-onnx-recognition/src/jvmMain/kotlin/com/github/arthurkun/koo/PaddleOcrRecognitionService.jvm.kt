package com.github.arthurkun.koo

import com.github.arthurkun.koo.imaging.CvImage
import com.github.arthurkun.koo.imaging.withCvImageFromByteArray
import com.github.arthurkun.koo.imaging.withCvImageFromMat
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import com.github.arthurkun.koo.recognition.base.BaseRecognitionModel
import org.bytedeco.opencv.opencv_core.Mat

@OptIn(InternalKtOcrONNXApi::class)
public actual class PaddleOcrRecognitionService public constructor(
    internal actual val recognitionModel: RecognitionModel = BaseRecognitionModel,
    private val recognitionModelCachePolicy: RecognitionModelCachePolicy = RecognitionModelCachePolicy.KEEP_IN_MEMORY,
) : JvmRecognitionApi {

    private val recognitions = RecognitionModelManager(recognitionModelCachePolicy)

    internal actual fun checkOpen(): Unit = recognitions.checkOpen()

    public actual override suspend fun recognizeText(
        byteArray: ByteArray,
        recognitionModel: RecognitionModel,
    ): RecognitionResult = recognitions.withRecognition(recognitionModel) { recognition ->
        withCvImageFromByteArray(byteArray) { recognizeTextInternal(it, recognition) }
    }

    public suspend fun recognizeText(mat: Mat): RecognitionResult = recognizeText(mat, recognitionModel)

    public override suspend fun recognizeText(
        mat: Mat,
        recognitionModel: RecognitionModel,
    ): RecognitionResult = recognitions.withRecognition(recognitionModel) { recognition ->
        withCvImageFromMat(mat) { recognizeTextInternal(it, recognition) }
    }

    private suspend fun recognizeTextInternal(image: CvImage, recognition: PaddleOcrRecognition): RecognitionResult =
        recognition.detectText(image)

    public actual override fun close(): Unit = recognitions.closeWhenIdle()
}
