package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModel
import kotlinx.coroutines.CoroutineScope
import org.bytedeco.javacpp.indexer.FloatIndexer
import org.bytedeco.javacpp.indexer.IntIndexer
import org.bytedeco.javacpp.indexer.UByteIndexer
import org.bytedeco.opencv.global.opencv_core
import org.bytedeco.opencv.global.opencv_core.CV_32FC1
import org.bytedeco.opencv.global.opencv_core.CV_8UC1
import org.bytedeco.opencv.global.opencv_imgproc
import org.bytedeco.opencv.global.opencv_imgproc.CHAIN_APPROX_SIMPLE
import org.bytedeco.opencv.global.opencv_imgproc.RETR_LIST
import org.bytedeco.opencv.opencv_core.Mat
import org.bytedeco.opencv.opencv_core.MatVector
import org.bytedeco.opencv.opencv_core.Point2f
import org.bytedeco.opencv.opencv_core.Rect
import org.bytedeco.opencv.opencv_core.Scalar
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
    ): List<DetectedResults> = Mat(mapH, mapW, CV_32FC1).use { probabilities ->
        MatVector().use { contours ->
            Mat(mapH, mapW, CV_8UC1).use { binary ->
                fillMaps(probMap, probabilities, binary)
                Mat().use { hierarchy ->
                    opencv_imgproc.findContours(binary, contours, hierarchy, RETR_LIST, CHAIN_APPROX_SIMPLE)
                }
            }
            val count = min(contours.size().toInt(), detectionModel.detMaxCandidates)
            (0 until count).mapNotNull { i ->
                val rect = Mat().use { floats ->
                    // MatVector owns the contour returned by reference.
                    contours.get(i.toLong()).convertTo(floats, opencv_core.CV_32F)
                    rectangle(floats)
                }
                candidate(rect, mapH, mapW, srcH, srcW, { score(probabilities, it) }, ::refit)
            }
        }
    }

    private fun fillMaps(rows: Array<FloatArray>, probabilities: Mat, binary: Mat) {
        val threshold = detectionModel.detThresh
        probabilities.createIndexer<FloatIndexer>().use { values ->
            binary.createIndexer<UByteIndexer>().use { mask ->
                rows.forEachIndexed { y, row ->
                    for (x in row.indices) {
                        values.put(y.toLong(), x.toLong(), row[x])
                        mask.put(y.toLong(), x.toLong(), if (row[x] > threshold) 255 else 0)
                    }
                }
            }
        }
    }

    private fun rectangle(points: Mat): DetectionRectangle = opencv_imgproc.minAreaRect(points).use { rect ->
        Point2f(4).use { corners ->
            rect.points(corners)
            val size = rect.size()
            DetectionRectangle(
                min(size.width(), size.height()),
                List(4) { i ->
                    val point = corners.position(i.toLong())
                    doubleArrayOf(point.x().toDouble(), point.y().toDouble())
                },
            )
        }
    }

    private fun refit(points: List<DoubleArray>): DetectionRectangle =
        Mat(points.size, 1, opencv_core.CV_32FC2).use { polygon ->
            polygon.createIndexer<FloatIndexer>().use { idx ->
                points.forEachIndexed { i, point ->
                    idx.put(i.toLong(), 0L, 0L, point[0].toFloat())
                    idx.put(i.toLong(), 0L, 1L, point[1].toFloat())
                }
            }
            rectangle(polygon)
        }

    private fun score(probabilities: Mat, region: ScoreRegion): Float = with(region) {
        Scalar(0.0).use { zero -> Mat(height, width, CV_8UC1, zero) }.use { mask ->
            Mat(points.size, 1, opencv_core.CV_32SC2).use { polygon ->
                polygon.createIndexer<IntIndexer>().use { idx ->
                    points.forEachIndexed { i, point ->
                        idx.put(i.toLong(), 0L, 0L, point.x)
                        idx.put(i.toLong(), 0L, 1L, point.y)
                    }
                }
                MatVector(polygon).use { vector ->
                    Scalar(255.0).use { fill -> opencv_imgproc.fillPoly(mask, vector, fill) }
                }
            }
            Rect(x, y, width, height).use { bounds ->
                probabilities.apply(bounds).use { roi ->
                    opencv_core.mean(roi, mask).use { it.get(0).toFloat() }
                }
            }
        }
    }
}
