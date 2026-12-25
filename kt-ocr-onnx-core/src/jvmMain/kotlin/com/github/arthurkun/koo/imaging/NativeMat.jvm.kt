package com.github.arthurkun.koo.imaging

import com.github.arthurkun.koo.DetectedResults
import com.github.arthurkun.koo.InternalKtOcrONNXApi
import com.github.arthurkun.koo.OCRException
import com.github.arthurkun.koo.OCRImageProcessingException
import logcat.LogPriority
import logcat.asLog
import logcat.logcat
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.indexer.FloatIndexer
import org.bytedeco.javacpp.indexer.UByteIndexer
import org.bytedeco.opencv.global.opencv_core.BORDER_REPLICATE
import org.bytedeco.opencv.global.opencv_core.CV_32F
import org.bytedeco.opencv.global.opencv_core.CV_32FC2
import org.bytedeco.opencv.global.opencv_core.CV_32FC3
import org.bytedeco.opencv.global.opencv_core.CV_8U
import org.bytedeco.opencv.global.opencv_core.CV_8UC1
import org.bytedeco.opencv.global.opencv_core.ROTATE_90_COUNTERCLOCKWISE
import org.bytedeco.opencv.global.opencv_core.rotate
import org.bytedeco.opencv.global.opencv_imgcodecs.IMREAD_COLOR
import org.bytedeco.opencv.global.opencv_imgcodecs.IMREAD_GRAYSCALE
import org.bytedeco.opencv.global.opencv_imgcodecs.imdecode
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGR2RGB
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGRA2RGB
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_GRAY2BGR
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_GRAY2RGB
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_RGB2BGR
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_RGBA2BGR
import org.bytedeco.opencv.global.opencv_imgproc.INTER_CUBIC
import org.bytedeco.opencv.global.opencv_imgproc.cvtColor
import org.bytedeco.opencv.global.opencv_imgproc.getPerspectiveTransform
import org.bytedeco.opencv.global.opencv_imgproc.warpPerspective
import org.bytedeco.opencv.opencv_core.Mat
import org.bytedeco.opencv.opencv_core.Scalar
import kotlin.math.max
import kotlin.math.sqrt
import org.bytedeco.opencv.global.opencv_imgproc.resize as cvResize
import org.bytedeco.opencv.opencv_core.Size as CvSize

private const val TAG = "NativeMat"

/**
 * JVM implementation of [com.github.arthurkun.koo.imaging.NativeMat] using bytedeco OpenCV [Mat].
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
        get() = if (mat.empty()) 0 else mat.cols()

    public actual override val height: Int
        get() = if (mat.empty()) 0 else mat.rows()

    public actual override fun isEmpty(): Boolean = mat.empty()

    public actual override fun close() {
        try {
            mat.close()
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

        if (mat.depth() != CV_8U && mat.depth() != CV_32F) {
            throw OCRImageProcessingException("Expected an 8-bit or float image: $tag")
        }
        val rgbMat = Mat()
        return try {
            when (mat.channels()) {
                1 -> cvtColor(mat, rgbMat, COLOR_GRAY2RGB)

                3 -> cvtColor(mat, rgbMat, COLOR_BGR2RGB)

                4 -> cvtColor(mat, rgbMat, COLOR_BGRA2RGB)

                else -> throw OCRImageProcessingException(
                    "Unsupported channel count ${mat.channels()} for image: $tag",
                )
            }
            NativeMat(rgbMat, "$tag[rgb]")
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) {
                "Failed to convert mat to RGB: $tag ${e.asLog()}"
            }
            rgbMat.close()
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
                1 -> cvtColor(mat, bgrMat, COLOR_GRAY2BGR)

                3 -> cvtColor(mat, bgrMat, COLOR_RGB2BGR)

                4 -> cvtColor(mat, bgrMat, COLOR_RGBA2BGR)

                else -> throw OCRImageProcessingException(
                    "Unsupported channel count ${mat.channels()} for image: $tag",
                )
            }
            NativeMat(bgrMat, "$tag[bgr]")
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) {
                "Failed to convert mat to BGR: $tag ${e.asLog()}"
            }
            bgrMat.close()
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
            val channels = mat.channels()
            val result = DoubleArray(channels)
            when (mat.depth()) {
                CV_8U -> {
                    mat.createIndexer<UByteIndexer>().use { indexer ->
                        for (c in 0 until channels) {
                            result[c] = indexer.get(y.toLong(), x.toLong(), c.toLong()).toDouble()
                        }
                    }
                }

                CV_32F -> {
                    mat.createIndexer<FloatIndexer>().use { indexer ->
                        for (c in 0 until channels) {
                            result[c] = indexer.get(y.toLong(), x.toLong(), c.toLong()).toDouble()
                        }
                    }
                }

                else -> throw OCRImageProcessingException(
                    "Unsupported mat depth ${mat.depth()} for image: $tag",
                )
            }
            result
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
            CvSize(targetWidth, targetHeight).use { cvResize(mat, result, it) }
            if (result.empty()) {
                throw OCRImageProcessingException(
                    "Resize produced an empty image: $tag",
                )
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) {
                "Failed to resize mat: $tag ${e.asLog()}"
            }
            result.close()
            throw if (e is OCRException) {
                e
            } else {
                OCRImageProcessingException("Failed to resize image: $tag", cause = e)
            }
        }
        return NativeMat(result, "$tag[resized]")
    }

    public actual override fun convertToFloat(): NativeMat {
        return convertTo(CV_32FC3)
    }

    public override fun toString(): String = tag.ifBlank { "NativeMat(${width}x$height)" }

    public actual companion object {
        public actual suspend fun fromByteArray(
            byteArray: ByteArray,
            isColor: Boolean,
            tag: String,
        ): NativeMat = decodeImage(byteArray, tag) {
            BytePointer(*byteArray).use { bp ->
                Mat(1, byteArray.size, CV_8UC1, bp).use { buf ->
                    NativeMat(imdecode(buf, if (isColor) IMREAD_COLOR else IMREAD_GRAYSCALE), tag)
                }
            }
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
        Mat(4, 1, CV_32FC2).use { src ->
            Mat(4, 1, CV_32FC2).use { dst ->
                src.createIndexer<FloatIndexer>().use { idx ->
                    pts.forEachIndexed { i, pt ->
                        idx.put(i.toLong(), 0L, 0L, pt[0].toFloat())
                        idx.put(i.toLong(), 0L, 1L, pt[1].toFloat())
                    }
                }
                dst.createIndexer<FloatIndexer>().use { idx ->
                    for (i in 0L..3L) {
                        idx.put(i, 0L, 0L, if (i == 1L || i == 2L) (dstW - 1).toFloat() else 0f)
                        idx.put(i, 0L, 1L, if (i >= 2L) (dstH - 1).toFloat() else 0f)
                    }
                }
                getPerspectiveTransform(src, dst).use { transform ->
                    CvSize(dstW, dstH).use { size ->
                        Scalar().use { border ->
                            warpPerspective(mat, crop.mat, transform, size, INTER_CUBIC, BORDER_REPLICATE, border)
                        }
                    }
                }
            }
        }
        if (dstH.toDouble() / dstW >= 1.5) rotate(crop.mat, crop.mat, ROTATE_90_COUNTERCLOCKWISE)
    }
}
