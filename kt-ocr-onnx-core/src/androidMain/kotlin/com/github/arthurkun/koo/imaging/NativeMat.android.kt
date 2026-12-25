package com.github.arthurkun.koo.imaging

import android.graphics.Bitmap
import com.github.arthurkun.koo.DetectedResults
import com.github.arthurkun.koo.InternalKtOcrONNXApi
import com.github.arthurkun.koo.OCRException
import com.github.arthurkun.koo.OCRImageProcessingException
import logcat.LogPriority
import logcat.asLog
import logcat.logcat
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvException
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.geometry.Geometry
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.sqrt

private const val TAG = "NativeMat"

/**
 * Android implementation of [com.github.arthurkun.koo.imaging.NativeMat] using OpenCV [Mat].
 *
 * Internal to the module. External code should use [CvImage] instead.
 */
@InternalKtOcrONNXApi
public actual class NativeMat public constructor(
    public val mat: Mat = Mat(),
    public actual override val tag: String,
) : CvImage {

    internal constructor(mat: Mat = Mat()) : this(mat, "")

    public actual override val width: Int
        get() = if (mat.empty()) 0 else mat.width()

    public actual override val height: Int
        get() = if (mat.empty()) 0 else mat.height()

    public actual override fun isEmpty(): Boolean = mat.empty()

    public actual override fun close() {
        try {
            mat.release()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) {
                "Failed to release mat: $tag ${e.asLog()}"
            }
        }
    }

    public actual override fun toRgbCvImage(): NativeMat {
        if (mat.empty()) {
            throw OCRImageProcessingException(
                "Cannot convert an empty image to RGB: $tag",
            )
        }

        if (mat.depth() != CvType.CV_8U && mat.depth() != CvType.CV_32F) {
            throw OCRImageProcessingException("Expected an 8-bit or float image: $tag")
        }
        val rgbMat = Mat()
        return try {
            when (mat.channels()) {
                1 -> Imgproc.cvtColor(mat, rgbMat, Imgproc.COLOR_GRAY2RGB)

                3 -> Imgproc.cvtColor(mat, rgbMat, Imgproc.COLOR_BGR2RGB)

                4 -> Imgproc.cvtColor(mat, rgbMat, Imgproc.COLOR_BGRA2RGB)

                else -> throw OCRImageProcessingException(
                    "Unsupported channel count ${mat.channels()} for image: $tag",
                )
            }
            NativeMat(rgbMat, "$tag[rgb]")
        } catch (e: CvException) {
            logcat(LogPriority.ERROR, TAG) {
                "Failed to convert mat to RGB: $tag ${e.asLog()}"
            }
            rgbMat.release()
            throw OCRImageProcessingException("Failed to convert image to RGB: $tag", cause = e)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) {
                "Unexpected error converting mat to RGB: $tag ${e.asLog()}"
            }
            rgbMat.release()
            throw if (e is OCRException) {
                e
            } else {
                OCRImageProcessingException("Failed to convert image to RGB: $tag", cause = e)
            }
        }
    }

    public actual override fun toBgrCvImage(): NativeMat {
        if (mat.empty()) {
            throw OCRImageProcessingException(
                "Cannot convert an empty image to BGR: $tag",
            )
        }

        val bgrMat = Mat()
        return try {
            when (mat.channels()) {
                1 -> Imgproc.cvtColor(mat, bgrMat, Imgproc.COLOR_GRAY2BGR)

                3 -> Imgproc.cvtColor(mat, bgrMat, Imgproc.COLOR_RGB2BGR)

                4 -> Imgproc.cvtColor(mat, bgrMat, Imgproc.COLOR_RGBA2BGR)

                else -> throw OCRImageProcessingException(
                    "Unsupported channel count ${mat.channels()} for image: $tag",
                )
            }
            NativeMat(bgrMat, "$tag[bgr]")
        } catch (e: CvException) {
            logcat(LogPriority.ERROR, TAG) {
                "Failed to convert mat to BGR: $tag ${e.asLog()}"
            }
            bgrMat.release()
            throw OCRImageProcessingException("Failed to convert image to BGR: $tag", cause = e)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) {
                "Unexpected error converting mat to BGR: $tag ${e.asLog()}"
            }
            bgrMat.release()
            throw if (e is OCRException) {
                e
            } else {
                OCRImageProcessingException("Failed to convert image to BGR: $tag", cause = e)
            }
        }
    }

    public actual override fun getPixel(y: Int, x: Int): DoubleArray {
        if (mat.empty()) {
            throw OCRImageProcessingException(
                "Cannot read pixels from an empty image: $tag",
            )
        }
        if (y !in 0 until height || x !in 0 until width) {
            throw OCRImageProcessingException(
                "Pixel ($x, $y) is outside image bounds ${width}x$height: $tag",
            )
        }

        return try {
            mat.get(y, x)
                ?: throw OCRImageProcessingException(
                    "OpenCV returned no data for pixel ($x, $y): $tag",
                )
        } catch (e: Exception) {
            throw if (e is OCRException) {
                e
            } else {
                OCRImageProcessingException("Failed to read pixel data: $tag", cause = e)
            }
        }
    }

    private fun convertTo(outputType: Int): NativeMat {
        return NativeMat(tag = "$tag[converted]").populate { mat.convertTo(it.mat, outputType) }
    }

    public actual override fun resizeTo(targetHeight: Int, targetWidth: Int): NativeMat {
        if (mat.empty()) {
            throw OCRImageProcessingException(
                "Cannot resize an empty image: $tag",
            )
        }

        val result = Mat()
        try {
            Imgproc.resize(
                mat,
                result,
                Size(targetWidth.toDouble(), targetHeight.toDouble()),
            )
            if (result.empty()) {
                throw OCRImageProcessingException(
                    "Resize produced an empty image: $tag",
                )
            }
        } catch (e: CvException) {
            logcat(LogPriority.ERROR, TAG) {
                "Failed to resize mat: $tag ${e.asLog()}"
            }
            result.release()
            throw OCRImageProcessingException("Failed to resize image: $tag", cause = e)
        } catch (e: Exception) {
            result.release()
            throw if (e is OCRException) {
                e
            } else {
                OCRImageProcessingException("Failed to resize image: $tag", cause = e)
            }
        }
        return NativeMat(result, "$tag[resized]")
    }

    public actual override fun convertToFloat(): NativeMat {
        return convertTo(CvType.CV_32FC3)
    }

    public override fun toString(): String = tag.ifBlank { "NativeMat(${width}x$height)" }

    public actual companion object {
        public actual suspend fun fromByteArray(
            byteArray: ByteArray,
            isColor: Boolean,
            tag: String,
        ): NativeMat = decodeImage(byteArray, tag) {
            MatOfByte(*byteArray).use { buffer ->
                val mode = if (isColor) Imgcodecs.IMREAD_COLOR else Imgcodecs.IMREAD_GRAYSCALE
                NativeMat(Imgcodecs.imdecode(buffer, mode), tag)
            }
        }

        internal fun fromBitmap(bitmap: Bitmap, tag: String = ""): NativeMat {
            return NativeMat(tag = tag).populate { Utils.bitmapToMat(bitmap, it.mat) }
        }
    }
}

@InternalKtOcrONNXApi
public fun NativeMat.cropPerspective(box: DetectedResults): NativeMat {
    val pts = box.points.map { pt ->
        doubleArrayOf(
            pt.x.toDouble().coerceIn(0.0, width.toDouble()),
            pt.y.toDouble().coerceIn(0.0, height.toDouble()),
        )
    }

    val tl = pts[0]
    val tr = pts[1]
    val br = pts[2]
    val bl = pts[3]

    val widthTop = sqrt((tr[0] - tl[0]) * (tr[0] - tl[0]) + (tr[1] - tl[1]) * (tr[1] - tl[1]))
    val widthBot = sqrt((br[0] - bl[0]) * (br[0] - bl[0]) + (br[1] - bl[1]) * (br[1] - bl[1]))
    val dstW = max(widthTop, widthBot).toInt()

    val heightLeft = sqrt((bl[0] - tl[0]) * (bl[0] - tl[0]) + (bl[1] - tl[1]) * (bl[1] - tl[1]))
    val heightRight = sqrt((br[0] - tr[0]) * (br[0] - tr[0]) + (br[1] - tr[1]) * (br[1] - tr[1]))
    val dstH = max(heightLeft, heightRight).toInt()

    if (dstW <= 0 || dstH <= 0) return NativeMat(tag = "$tag[crop]")

    return NativeMat(tag = "$tag[crop]").populate { crop ->
        MatOfPoint2f(*pts.map { Point(it[0], it[1]) }.toTypedArray()).use { src ->
            val right = (dstW - 1).toDouble()
            val bottom = (dstH - 1).toDouble()
            MatOfPoint2f(Point(), Point(right, 0.0), Point(right, bottom), Point(0.0, bottom)).use { dst ->
                Geometry.getPerspectiveTransform(src, dst).use { transform ->
                    Imgproc.warpPerspective(
                        mat,
                        crop.mat,
                        transform,
                        Size(dstW.toDouble(), dstH.toDouble()),
                        Imgproc.INTER_CUBIC,
                        Core.BORDER_REPLICATE,
                    )
                }
            }
        }
        if (dstH.toDouble() / dstW >= 1.5) Core.rotate(crop.mat, crop.mat, Core.ROTATE_90_COUNTERCLOCKWISE)
    }
}
