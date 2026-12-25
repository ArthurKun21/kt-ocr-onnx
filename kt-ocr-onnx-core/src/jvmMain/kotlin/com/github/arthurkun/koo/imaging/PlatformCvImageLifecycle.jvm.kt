package com.github.arthurkun.koo.imaging

import com.github.arthurkun.koo.InternalKtOcrONNXApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bytedeco.opencv.opencv_core.Mat

@InternalKtOcrONNXApi
public suspend fun <T> withRgbCvImageFromMat(
    mat: Mat,
    tag: String = "ocr_input",
    block: suspend (CvImage) -> T,
): T = withContext(Dispatchers.Default) {
    NativeMat(mat, tag).toRgbCvImage().use { block(it) }
}

@InternalKtOcrONNXApi
public suspend fun <T> withCvImageFromMat(
    mat: Mat,
    tag: String = "ocr_input",
    block: suspend (CvImage) -> T,
): T {
    val image = NativeMat(mat, tag)
    return block(image)
}
