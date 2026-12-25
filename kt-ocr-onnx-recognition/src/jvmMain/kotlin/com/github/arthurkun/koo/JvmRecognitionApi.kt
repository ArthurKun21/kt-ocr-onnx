package com.github.arthurkun.koo

import com.github.arthurkun.koo.recognition.RecognitionModel
import org.bytedeco.opencv.opencv_core.Mat

public interface JvmRecognitionApi : RecognitionApi {

    public suspend fun recognizeText(
        mat: Mat,
        recognitionModel: RecognitionModel = defaultRecognizer,
    ): RecognitionResult
}
