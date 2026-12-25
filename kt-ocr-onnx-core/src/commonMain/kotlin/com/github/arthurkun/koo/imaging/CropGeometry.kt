package com.github.arthurkun.koo.imaging

import com.github.arthurkun.koo.DetectedResults
import com.github.arthurkun.koo.InternalKtOcrONNXApi
import com.github.arthurkun.koo.OCRImageProcessingException
import kotlin.math.max
import kotlin.math.sqrt

internal data class CropGeometry(val points: List<DoubleArray>, val width: Int, val height: Int)

@OptIn(InternalKtOcrONNXApi::class)
internal fun CvImage.cropGeometry(box: DetectedResults): CropGeometry {
    if (box.points.size != 4) throw OCRImageProcessingException("A perspective crop needs four points")
    val sourceWidth = width
    val sourceHeight = height
    val points = box.points.map {
        doubleArrayOf(it.x.coerceIn(0, sourceWidth).toDouble(), it.y.coerceIn(0, sourceHeight).toDouble())
    }
    fun length(a: Int, b: Int): Double {
        val dx = points[a][0] - points[b][0]
        val dy = points[a][1] - points[b][1]
        return sqrt(dx * dx + dy * dy)
    }
    return CropGeometry(
        points,
        max(length(0, 1), length(3, 2)).toInt(),
        max(length(0, 3), length(1, 2)).toInt(),
    )
}
