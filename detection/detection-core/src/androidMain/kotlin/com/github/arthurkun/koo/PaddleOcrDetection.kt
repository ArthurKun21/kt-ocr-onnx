package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import kotlinx.coroutines.CoroutineScope
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.geometry.Geometry
import org.opencv.imgproc.Imgproc
import kotlin.math.min

@InternalKtOcrONNXApi
public class PaddleOcrDetection(
    detectionModel: DetectionModel,
) : PaddleOcrDetectionBase(detectionModel) {
    @Suppress("UNUSED_PARAMETER")
    public constructor(scope: CoroutineScope, detectionModel: DetectionModel) : this(detectionModel)

    override fun dbPostProcess(
        probMap: Array<FloatArray>,
        mapH: Int,
        mapW: Int,
        srcH: Int,
        srcW: Int,
    ): List<DetectedResults> = Mat(mapH, mapW, CvType.CV_32FC1).use { probabilities ->
        val contours = mutableListOf<MatOfPoint>()
        try {
            Mat(mapH, mapW, CvType.CV_8UC1).use { binary ->
                val row = ByteArray(mapW)
                val threshold = detectionModel.detThresh
                probMap.forEachIndexed { y, values ->
                    probabilities.put(y, 0, values)
                    for (x in row.indices) row[x] = if (values[x] > threshold) -1 else 0
                    binary.put(y, 0, row)
                }
                Mat().use { hierarchy ->
                    Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
                }
            }
            val count = min(contours.size, detectionModel.detMaxCandidates)
            (0 until count).mapNotNull { i ->
                val rect = MatOfPoint2f(*contours[i].toArray()).use { rectangle(it) }
                candidate(rect, mapH, mapW, srcH, srcW, { score(probabilities, it) }) { points ->
                    MatOfPoint2f(*points.map { Point(it[0], it[1]) }.toTypedArray()).use { rectangle(it) }
                }
            }
        } finally {
            // findContours allocates the full list, including entries beyond the candidate limit.
            contours.forEach { it.release() }
        }
    }

    private fun rectangle(points: MatOfPoint2f): DetectionRectangle {
        val rect = Geometry.minAreaRect(points)
        val corners = arrayOfNulls<Point>(4)
        rect.points(corners)
        return DetectionRectangle(
            min(rect.size.width, rect.size.height).toFloat(),
            corners.requireNoNulls().map { doubleArrayOf(it.x, it.y) },
        )
    }

    private fun score(probabilities: Mat, region: ScoreRegion): Float = with(region) {
        Mat.zeros(height, width, CvType.CV_8UC1).use { mask ->
            MatOfPoint(*points.map { Point(it.x.toDouble(), it.y.toDouble()) }.toTypedArray()).use { polygon ->
                Imgproc.fillPoly(mask, listOf(polygon), Scalar(255.0))
            }
            probabilities.submat(y, y + height, x, x + width).use { roi ->
                Core.mean(roi, mask).`val`[0].toFloat()
            }
        }
    }
}

private inline fun <T : Mat, R> T.use(block: (T) -> R): R = try {
    block(this)
} finally {
    release()
}
