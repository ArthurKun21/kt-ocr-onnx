package com.github.arthurkun.koo.imaging

import com.github.arthurkun.koo.InternalKtOcrONNXApi
import com.github.arthurkun.koo.OCRException
import com.github.arthurkun.koo.OCRImageDecodeException
import com.github.arthurkun.koo.OCRImageProcessingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Keep ownership outside withContext: prompt cancellation can discard a returned native handle.
@OptIn(InternalKtOcrONNXApi::class)
internal suspend fun decodeImage(bytes: ByteArray, tag: String, decode: () -> NativeMat): NativeMat {
    if (bytes.isEmpty()) throw OCRImageDecodeException("Empty encoded image: $tag")
    var pending: NativeMat? = null
    try {
        withContext(Dispatchers.Default) { pending = decode() }
        val image = checkNotNull(pending)
        if (image.isEmpty()) throw OCRImageDecodeException("Decoded image is empty: $tag")
        pending = null
        return image
    } catch (e: CancellationException) {
        throw e
    } catch (e: OCRException) {
        throw e
    } catch (e: Exception) {
        throw OCRImageDecodeException("Failed to decode image: $tag", e)
    } finally {
        pending?.close()
    }
}

/** Only use on newly allocated destinations. A borrowed source must never be closed here. */
@OptIn(InternalKtOcrONNXApi::class)
internal inline fun NativeMat.populate(write: (NativeMat) -> Unit): NativeMat {
    var success = false
    try {
        write(this)
        success = true
        return this
    } catch (e: OCRException) {
        throw e
    } catch (e: Exception) {
        throw OCRImageProcessingException("Image operation failed: $tag", e)
    } finally {
        if (!success) close()
    }
}

@InternalKtOcrONNXApi
public suspend fun <T> withRgbCvImageFromByteArray(
    byteArray: ByteArray,
    tag: String = "ocr_input",
    block: suspend (CvImage) -> T,
): T {
    val image = CvImage.fromByteArray(byteArray, isColor = true, tag = tag)
    return try {
        withRgbCvImage(image, block)
    } finally {
        image.close()
    }
}

@InternalKtOcrONNXApi
public suspend fun <T> withCvImageFromByteArray(
    byteArray: ByteArray,
    tag: String = "ocr_input",
    block: suspend (CvImage) -> T,
): T {
    val image = CvImage.fromByteArray(byteArray, isColor = true, tag = tag)
    return try {
        block(image)
    } finally {
        image.close()
    }
}

@InternalKtOcrONNXApi
public suspend fun <T> withRgbCvImage(
    image: CvImage,
    block: suspend (CvImage) -> T,
): T {
    val rgbImage = image.toRgbCvImage()
    return try {
        block(rgbImage)
    } finally {
        rgbImage.close()
    }
}

@InternalKtOcrONNXApi
public suspend fun <T> withBgrCvImage(
    image: CvImage,
    block: suspend (CvImage) -> T,
): T {
    val bgrImage = image.toBgrCvImage()
    return try {
        block(bgrImage)
    } finally {
        bgrImage.close()
    }
}
