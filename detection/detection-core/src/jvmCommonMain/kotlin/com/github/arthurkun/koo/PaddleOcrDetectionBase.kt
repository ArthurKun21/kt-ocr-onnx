package com.github.arthurkun.koo

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.imaging.CvImage
import com.github.micycle1.clipper2.Clipper
import com.github.micycle1.clipper2.core.Path64
import com.github.micycle1.clipper2.core.Paths64
import com.github.micycle1.clipper2.core.Point64
import com.github.micycle1.clipper2.offset.EndType
import com.github.micycle1.clipper2.offset.JoinType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import logcat.asLog
import logcat.logcat
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Abstract base class for text detection using a PaddleOCR DB (Differentiable Binarization) ONNX
 * model.
 *
 * Contains all platform-independent logic: ONNX model loading, preprocessing, polygon utilities,
 * and lifecycle management. Platform-specific subclasses implement [dbPostProcess] which uses
 * OpenCV APIs that differ between Android and JVM.
 *
 * ## Pipeline
 *
 * 1. **Preprocessing**: Resize (max side capped at `detLimitSideLen`, round to 32), ImageNet
 *    normalize, HWC -> NCHW
 * 2. **Inference**: ONNX model produces a probability map (1, 1, H, W)
 * 3. **Postprocessing**: DB algorithm — binarize, find contours, score, unclip, scale back
 *
 * ## PaddleOCR Reference
 *
 * - **DetResizeForTest**: https://github.com/PaddlePaddle/PaddleOCR/blob/main/ppocr/data/imaug/operators.py
 * - **DBPostProcess**: https://github.com/PaddlePaddle/PaddleOCR/blob/main/ppocr/postprocess/db_postprocess.py
 * - **PP-OCRv6 config**: configs/det/PP-OCRv6/PP-OCRv6_small_det.yml
 */
@InternalKtOcrONNXApi
public abstract class PaddleOcrDetectionBase(
    protected val detectionModel: DetectionModel,
) : AutoCloseable {
    @Suppress("UNUSED_PARAMETER")
    public constructor(scope: CoroutineScope, detectionModel: DetectionModel) : this(detectionModel)

    private val lifetime = OcrLifetime(::cleanup)
    private val mutex = Mutex()

    // ORT borrows these options until the session closes. The environment is process-owned.
    private var sessionOptions: OrtSession.SessionOptions? = null
    private var session: OrtSession? = null

    private suspend fun initializeModel(): OrtSession {
        try {
            val bytes = detectionModel.loadModelBytes()
            currentCoroutineContext().ensureActive()
            val options = OrtSession.SessionOptions()
            sessionOptions = options
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.EXTENDED_OPT)
            return OrtEnvironment.getEnvironment().createSession(bytes, options).also { session = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OCRInitializationException("Failed to initialize detection model", cause = e)
        } finally {
            if (session == null) cleanup()
        }
    }

    /**
     * Detects text regions in the given image.
     *
     * @param image Input image in RGB order.
     * @return List of detected text region boxes with scores
     */
    public suspend fun detect(image: CvImage): List<DetectedResults> = lifetime.withRequest {
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val activeSession = session ?: initializeModel()
                currentCoroutineContext().ensureActive()
                try {
                    runDetection(image, activeSession)
                } catch (t: Exception) {
                    if (t is CancellationException) {
                        throw t
                    }

                    logcat(LogPriority.ERROR, TAG) { "Error during detection: ${t.asLog()}" }
                    throw if (t is OCRException) {
                        t
                    } else {
                        OCRInferenceException("Error during detection", cause = t)
                    }
                }
            }
        }
    }

    private fun runDetection(inputImage: CvImage, session: OrtSession): List<DetectedResults> {
        val env = OrtEnvironment.getEnvironment()

        val srcH = inputImage.height
        val srcW = inputImage.width

        // Preprocess
        val (inputTensor, resizeH, resizeW) = preprocessImage(inputImage, env)

        // Run inference
        val probMap = inputTensor.use { tensor ->
            session.run(mapOf("x" to tensor)).use { output ->
                val raw = output.get(0) as? OnnxTensor
                    ?: throw OCRModelOutputException("Expected a detection tensor")
                val shape = raw.info.shape
                if (!shape.contentEquals(longArrayOf(1, 1, resizeH.toLong(), resizeW.toLong()))) {
                    throw OCRModelOutputException("Unexpected detection shape: ${shape.contentToString()}")
                }
                val batch = (raw.value as? Array<*>)?.singleOrNull() as? Array<*>
                val rows = batch?.singleOrNull() as? Array<*>
                    ?: throw OCRModelOutputException("Invalid detection output")
                Array(resizeH) { index ->
                    rows[index] as? FloatArray ?: throw OCRModelOutputException("Expected float detection rows")
                }
            }
        }

        // Postprocess with DB algorithm
        return dbPostProcess(probMap, resizeH, resizeW, srcH, srcW)
    }

    /**
     * Preprocesses an image for the detection model.
     *
     * Steps (matching PaddleOCR Python pipeline):
     * 1. DetResizeForTest: resize so max side <= 960, both dims rounded to multiple of 32
     * 2. NormalizeImage: ImageNet normalization (pixel/255 - mean) / std
     * 3. ToCHWImage: HWC → CHW
     * 4. Add batch dim: CHW → NCHW
     *
     * @return Triple of (tensor, resizedHeight, resizedWidth)
     */
    private fun preprocessImage(
        inputImage: CvImage,
        env: OrtEnvironment,
    ): Triple<OnnxTensor, Int, Int> {
        val h = inputImage.height
        val w = inputImage.width

        // DetResizeForTest with limit_type="max" semantics, mirroring the Python inference driver
        // default (tools/infer/utility.py: det_limit_side_len=960, det_limit_type="max").
        val limitSideLen = detectionModel.detLimitSideLen
        val roundTo = detectionModel.detRoundTo
        val mean = detectionModel.detMean
        val std = detectionModel.detStd
        if (limitSideLen <= 0 || roundTo <= 0 || mean.size != CHANNELS || std.size != CHANNELS ||
            mean.any { !it.isFinite() } || std.any { !it.isFinite() || it <= 0f }
        ) {
            throw OCRImageProcessingException("Invalid detection resize or normalization parameters")
        }
        val ratio = if (max(h, w) > limitSideLen) {
            limitSideLen.toFloat() / max(h, w).toFloat()
        } else {
            1.0f
        }

        val resizeH = max((h * ratio / roundTo).roundToInt() * roundTo, roundTo)
        val resizeW = max((w * ratio / roundTo).roundToInt() * roundTo, roundTo)

        // Resize
        val resizedImage = inputImage.resizeTo(resizeH, resizeW)
        val floatImage = try {
            resizedImage.convertToFloat()
        } finally {
            resizedImage.close()
        }

        val buffer = floatImage.use {
            val buffer = FloatBuffer.allocate(CHANNELS * resizeH * resizeW)
            // Service inputs are normalized to RGB before reaching the shared OCR pipeline.
            // Apply ImageNet mean/std in RGB order.
            for (c in 0 until CHANNELS) {
                for (y in 0 until resizeH) {
                    for (x in 0 until resizeW) {
                        val pixel = floatImage.getPixel(y, x)
                        val normalized = (pixel[c].toFloat() / 255.0f - mean[c]) / std[c]
                        val index = c * resizeH * resizeW + y * resizeW + x
                        buffer.put(index, normalized)
                    }
                }
            }
            buffer
        }

        buffer.rewind()

        val tensor = OnnxTensor.createTensor(
            env,
            buffer,
            longArrayOf(1, CHANNELS.toLong(), resizeH.toLong(), resizeW.toLong()),
        )

        return Triple(tensor, resizeH, resizeW)
    }

    /**
     * DB (Differentiable Binarization) postprocessing.
     *
     * Platform-specific: uses OpenCV APIs for Mat operations, contour finding, and score computation.
     *
     * @param probMap Probability map from model output, shape [H][W] (row-major)
     * @param mapH Height of the probability map
     * @param mapW Width of the probability map
     * @param srcH Original image height
     * @param srcW Original image width
     * @return List of detected text boxes
     */
    protected abstract fun dbPostProcess(
        probMap: Array<FloatArray>,
        mapH: Int,
        mapW: Int,
        srcH: Int,
        srcW: Int,
    ): List<DetectedResults>

    internal fun candidate(
        rectangle: DetectionRectangle,
        mapH: Int,
        mapW: Int,
        srcH: Int,
        srcW: Int,
        scoreRegion: (ScoreRegion) -> Float,
        refit: (List<DoubleArray>) -> DetectionRectangle,
    ): DetectedResults? {
        if (rectangle.shortSide < detectionModel.detMinSize) return null
        val points = getMiniBoxPoints(rectangle.points)
        val left = floor(points.minOf { it[0] }).toInt().coerceIn(0, mapW - 1)
        val right = ceil(points.maxOf { it[0] }).toInt().coerceIn(0, mapW - 1)
        val top = floor(points.minOf { it[1] }).toInt().coerceIn(0, mapH - 1)
        val bottom = ceil(points.maxOf { it[1] }).toInt().coerceIn(0, mapH - 1)
        if (left >= right || top >= bottom) return null
        val shifted = points.map {
            BoxPoint(
                (it[0] - left).roundToInt().coerceIn(0, right - left),
                (it[1] - top).roundToInt().coerceIn(0, bottom - top),
            )
        }
        val score = scoreRegion(ScoreRegion(left, top, right - left + 1, bottom - top + 1, shifted))
        if (score < detectionModel.detBoxThresh) return null
        val expanded = unclipPolygon(points)
        if (expanded.isEmpty()) return null
        val fitted = refit(expanded)
        if (fitted.shortSide < detectionModel.detMinSize + 2) return null
        val scaled = getMiniBoxPoints(fitted.points).map {
            BoxPoint(
                (it[0] / mapW * srcW).roundToInt().coerceIn(0, srcW),
                (it[1] / mapH * srcH).roundToInt().coerceIn(0, srcH),
            )
        }
        return DetectedResults(scaled, score)
    }

    /**
     * Sorts 4 rectangle corner points into clockwise order:
     * top-left, top-right, bottom-right, bottom-left.
     *
     * Reference: ppocr/postprocess/db_postprocess.py get_mini_boxes
     */
    protected fun getMiniBoxPoints(points: List<DoubleArray>): List<DoubleArray> {
        // Sort by x coordinate
        val sorted = points.sortedBy { it[0] }

        // Left two points (smaller x)
        val left = sorted.subList(0, 2)
        // Right two points (larger x)
        val right = sorted.subList(2, 4)

        // Among left points: smaller y = top-left, larger y = bottom-left
        val (topLeft, bottomLeft) = if (left[0][1] <= left[1][1]) {
            left[0] to left[1]
        } else {
            left[1] to left[0]
        }

        // Among right points: smaller y = top-right, larger y = bottom-right
        val (topRight, bottomRight) = if (right[0][1] <= right[1][1]) {
            right[0] to right[1]
        } else {
            right[1] to right[0]
        }

        return listOf(topLeft, topRight, bottomRight, bottomLeft)
    }

    /**
     * Expands a polygon outward using the Clipper library.
     *
     * The expansion distance is: area * unclip_ratio / perimeter
     *
     * Reference: ppocr/postprocess/db_postprocess.py unclip
     *
     * Uses Clipper2-java with JoinType.Round and EndType.Polygon.
     */
    protected fun unclipPolygon(points: List<DoubleArray>): List<DoubleArray> {
        val area = polygonArea(points)
        val perimeter = polygonPerimeter(points)
        if (perimeter <= 0) return emptyList()

        val distance = area * detectionModel.detUnclipRatio / perimeter

        // Scale to integer coordinates for Clipper2 (it uses long internally)
        val scaleFactor = 1000.0
        val path = Path64()
        for (pt in points) {
            path.add(Point64((pt[0] * scaleFactor).toLong(), (pt[1] * scaleFactor).toLong()))
        }

        val paths = Paths64()
        paths.add(path)

        val expanded = Clipper.inflatePaths(
            paths,
            distance * scaleFactor,
            JoinType.Round,
            EndType.Polygon,
        )

        if (expanded.isEmpty()) return emptyList()

        // Take the first (and typically only) result polygon
        val resultPath = expanded[0]
        return resultPath.map { pt ->
            doubleArrayOf(pt.x / scaleFactor, pt.y / scaleFactor)
        }
    }

    private fun polygonArea(points: List<DoubleArray>): Float {
        val n = points.size
        var area = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            area += points[i][0] * points[j][1]
            area -= points[j][0] * points[i][1]
        }
        return (abs(area) / 2.0).toFloat()
    }

    private fun polygonPerimeter(points: List<DoubleArray>): Float {
        val n = points.size
        var perimeter = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            val dx = points[j][0] - points[i][0]
            val dy = points[j][1] - points[i][1]
            perimeter += sqrt(dx * dx + dy * dy)
        }
        return perimeter.toFloat()
    }

    private fun cleanup() {
        try {
            session?.close()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) { "Failed to close session: ${e.asLog()}" }
        } finally {
            session = null
        }

        try {
            sessionOptions?.close()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, TAG) { "Failed to close session options: ${e.asLog()}" }
        } finally {
            sessionOptions = null
        }
    }

    public suspend fun closeSuspending(): Unit = close()

    public override fun close(): Unit = lifetime.close()
}

private const val TAG = "PaddleOcrDetection"

internal class DetectionRectangle(val shortSide: Float, val points: List<DoubleArray>)

internal class ScoreRegion(val x: Int, val y: Int, val width: Int, val height: Int, val points: List<BoxPoint>)
