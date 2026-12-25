package com.github.arthurkun.koo

import com.github.arthurkun.koo.imaging.CvImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(InternalKtOcrONNXApi::class)
class OcrPipelineTest {

    @Test
    fun shortImageSkipsDetectionAndEmptyDetectionsFallBack() = runTest {
        for (height in listOf(96, 97)) {
            val image = FakeCvImage(120, height)
            var detections = 0
            val results = runDetectAndRecognizePipeline(
                image,
                detectText = {
                    detections++
                    emptyList()
                },
                recognizeText = { RecognitionResult("line", 0.75f) },
                cropFromBox = { error("No regions") },
                log = {},
            )
            assertEquals(if (height == 96) 0 else 1, detections)
            assertEquals(listOf(OcrResult(wholeImageBox(image), "line", 0.75f)), results)
            assertEquals(0, image.closeCount)
        }
    }

    @Test
    fun skippedAndBlankCropsCloseBeforeWholeImageFallback() = runTest {
        val image = FakeCvImage(120, 150)
        val crops = listOf(FakeCvImage(0, 0), FakeCvImage(80, 9), FakeCvImage(80, 10))
        var index = 0
        val visited = mutableListOf<CvImage>()
        val results = runDetectAndRecognizePipeline(
            image,
            detectText = { crops.indices.map { box(0, 25 * it) } },
            recognizeText = {
                visited.add(it)
                if (it === image) assertEquals(listOf(1, 1, 1), crops.map { crop -> crop.closeCount })
                RecognitionResult(" ", 0f)
            },
            cropFromBox = { crops[index++] },
            log = {},
        )
        assertEquals(emptyList(), results)
        assertEquals(listOf<CvImage>(crops.last(), image), visited)
        assertEquals(0, image.closeCount)
    }

    @Test
    fun cancelledRecognitionClosesOnlyTheCrop() = runTest {
        val image = FakeCvImage(120, 150)
        val crop = FakeCvImage(80, 20)
        assertFailsWith<CancellationException> {
            runDetectAndRecognizePipeline(
                image,
                detectText = { listOf(box(10, 20)) },
                recognizeText = { throw CancellationException("Cancelled crop") },
                cropFromBox = { crop },
                log = {},
            )
        }
        assertEquals(1, crop.closeCount)
        assertEquals(0, image.closeCount)
    }

    @Test
    fun testSortedForReadingOrderGroupsRowsThenColumns() {
        val boxTopRight = box(left = 120, top = 12)
        val boxBottomLeft = box(left = 20, top = 38)
        val boxTopLeft = box(left = 10, top = 10)
        val boxBottomRight = box(left = 130, top = 40)

        val sorted = listOf(boxTopRight, boxBottomLeft, boxTopLeft, boxBottomRight).sortedForReadingOrder()

        val minXs = sorted.map { it.points.minOf { point -> point.x } }
        assertEquals(listOf(10, 120, 20, 130), minXs)
    }

    @Test
    fun testWholeImageBoxUsesImageBounds() {
        val image = FakeCvImage(width = 320, height = 180)

        val fullBox = wholeImageBox(image)

        assertEquals(4, fullBox.points.size)
        assertEquals(BoxPoint(0, 0), fullBox.points[0])
        assertEquals(BoxPoint(320, 0), fullBox.points[1])
        assertEquals(BoxPoint(320, 180), fullBox.points[2])
        assertEquals(BoxPoint(0, 180), fullBox.points[3])
        assertEquals(1.0f, fullBox.score)
    }

    private fun box(left: Int, top: Int): DetectedResults {
        val width = 40
        val height = 14
        return DetectedResults(
            points = listOf(
                BoxPoint(left, top),
                BoxPoint(left + width, top),
                BoxPoint(left + width, top + height),
                BoxPoint(left, top + height),
            ),
            score = 0.9f,
        )
    }
}

@OptIn(InternalKtOcrONNXApi::class)
private class FakeCvImage(
    override val width: Int,
    override val height: Int,
) : CvImage {
    override val tag: String = "fake"

    var closeCount: Int = 0
        private set

    override fun isEmpty(): Boolean = width == 0 || height == 0

    override fun resizeTo(targetHeight: Int, targetWidth: Int): CvImage {
        throw UnsupportedOperationException("Not needed for this test")
    }

    override fun toRgbCvImage(): CvImage {
        throw UnsupportedOperationException("Not needed for this test")
    }

    override fun toBgrCvImage(): CvImage {
        throw UnsupportedOperationException("Not needed for this test")
    }

    override fun getPixel(y: Int, x: Int): DoubleArray {
        throw UnsupportedOperationException("Not needed for this test")
    }

    override fun convertToFloat(): CvImage {
        throw UnsupportedOperationException("Not needed for this test")
    }

    override fun close() {
        closeCount++
    }
}
