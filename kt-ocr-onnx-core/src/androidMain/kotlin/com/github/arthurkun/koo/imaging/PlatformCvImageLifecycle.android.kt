package com.github.arthurkun.koo.imaging

import android.graphics.Bitmap
import com.github.arthurkun.koo.InternalKtOcrONNXApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

@InternalKtOcrONNXApi
public suspend fun <T> withRgbCvImageFromBitmap(
    bitmap: Bitmap,
    tag: String = "ocr_input",
    block: suspend (CvImage) -> T,
): T = withContext(Dispatchers.Default) {
    // bitmapToMat always produces RGBA; an OpenCV input Mat normally supplies BGRA instead.
    NativeMat.fromBitmap(bitmap, tag).use { rgba ->
        NativeMat(tag = "$tag[rgb]").populate { Imgproc.cvtColor(rgba.mat, it.mat, Imgproc.COLOR_RGBA2RGB) }
    }.use { block(it) }
}

@InternalKtOcrONNXApi
public suspend fun <T> withBgrCvImageFromBitmap(
    bitmap: Bitmap,
    tag: String = "ocr_input",
    block: suspend (CvImage) -> T,
): T = withContext(Dispatchers.Default) {
    NativeMat.fromBitmap(bitmap, tag).use { it.toBgrCvImage() }.use { block(it) }
}

@InternalKtOcrONNXApi
public suspend fun <T> withCvImageFromBitmap(
    bitmap: Bitmap,
    tag: String = "ocr_input",
    block: suspend (CvImage) -> T,
): T {
    val image = cvImageFromBitmap(bitmap, tag)
    return try {
        block(image)
    } finally {
        image.close()
    }
}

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
