package com.github.arthurkun.koo

import assertk.assertThat
import assertk.assertions.each
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNotEmpty
import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.detection.base.BaseDetectionModel
import com.github.arthurkun.koo.imaging.CvImage
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Abstract base class for PaddleOcrDetectionService tests.
 *
 * Provides shared test logic for both JVM and Android device tests.
 * Each platform implements [loadTestResourceBytes] to load test assets
 * from the appropriate location.
 */
@OptIn(InternalKtOcrONNXApi::class)
abstract class PaddleOcrDetectionServiceTestBase {

    abstract fun loadTestResourceBytes(path: String): ByteArray

    abstract fun listTestResourceDirectories(path: String): List<String>

    protected abstract fun createPaddleOcrDetectionService(
        detectionModel: DetectionModel = BaseDetectionModel,
        detectionModelCachePolicy: DetectionModelCachePolicy = DetectionModelCachePolicy.KEEP_IN_MEMORY,
    ): DetectionApi

    private lateinit var detectionService: DetectionApi

    @BeforeTest
    open fun setUp() {
        initOpenCV()
        detectionService = createPaddleOcrDetectionService()
    }

    @AfterTest
    open fun tearDown() {
        detectionService.close()
    }

    private suspend fun loadTestImage(path: String): CvImage {
        val bytes = loadTestResourceBytes(path)
        val image = CvImage.fromByteArray(bytes, isColor = true, tag = "det-test")
        return try {
            image.toRgbCvImage()
        } finally {
            image.close()
        }
    }

    @Test
    fun reentrantCloseDuringPreprocessingDoesNotInvalidateTheActiveSession() = runTest {
        val bytes = loadTestResourceBytes(defaultDetectionTestCase().imagePath)
        val detector = object : DetectionModel by BaseDetectionModel {
            override val id = "close-during-normalization"
            override val detMean: FloatArray
                get() {
                    detectionService.close()
                    return BaseDetectionModel.detMean
                }
        }
        assertThat(detectionService.detectText(bytes, detector)).isNotEmpty()
        assertFailsWith<OCRClosedException> { detectionService.detectText(bytes) }
    }

    @Test
    fun failedPostprocessingReleasesTemporariesAndCanRetry() = runTest {
        val bytes = loadTestResourceBytes(defaultDetectionTestCase().imagePath)
        var fail = true
        val detector = object : DetectionModel by BaseDetectionModel {
            override val id = "fail-during-postprocessing"
            override val detThresh: Float
                get() {
                    if (fail) error("injected failure after mask allocation")
                    return BaseDetectionModel.detThresh
                }
        }
        assertFailsWith<OCRInferenceException> { detectionService.detectText(bytes, detector) }
        fail = false
        assertThat(detectionService.detectText(bytes, detector)).isNotEmpty()
    }

    @Test
    fun contoursBeyondCandidateLimitAreDiscarded() = runTest {
        val bytes = loadTestResourceBytes("pipeline/lines.png")
        val limited = object : DetectionModel by BaseDetectionModel {
            override val id = "limited"
            override val detMaxCandidates = 1
        }
        assertTrue(detectionService.detectText(bytes).size >= 2)
        repeat(3) {
            assertTrue(detectionService.detectText(bytes, limited).size <= 1)
        }
    }

    @Test
    fun emptyAndInvalidInputsAreDecodeErrors() = runTest {
        for (bytes in listOf(byteArrayOf(), byteArrayOf(1, 2, 3))) {
            assertFailsWith<OCRImageDecodeException> { detectionService.detectText(bytes) }
        }
    }

    @Test
    fun constructorDetectorIsUsedThroughInterface() = runTest {
        val bytes = loadTestResourceBytes(defaultDetectionTestCase().imagePath)
        val model = CountingDetectionModel()
        createPaddleOcrDetectionService(model).use { service ->
            service.detectText(bytes)
            assertThat(model.modelLoadCount).isEqualTo(1)
        }
    }

    @Test
    fun testDetectReturnsBoxes() = runTest {
        for (testCase in loadDetectionTestCases()) {
            val boxes = detectionService.detectText(loadTestResourceBytes(testCase.imagePath))
            assertThat(boxes).isNotEmpty()
        }
    }

    @Test
    fun testDetectedBoxesHaveValidCoordinates() = runTest {
        for (testCase in loadDetectionTestCases()) {
            val image = loadTestImage(testCase.imagePath)
            try {
                val w = image.width
                val h = image.height
                val boxes = detectionService.detectText(loadTestResourceBytes(testCase.imagePath))

                assertThat(boxes).isNotEmpty()
                assertThat(boxes).each { box ->
                    box.transform { it.points }.each { point ->
                        point.transform { it.x }.isGreaterThanOrEqualTo(0)
                        point.transform { it.x }.isLessThanOrEqualTo(w)
                        point.transform { it.y }.isGreaterThanOrEqualTo(0)
                        point.transform { it.y }.isLessThanOrEqualTo(h)
                    }
                    box.transform { it.score }.isGreaterThanOrEqualTo(BaseDetectionModel.detBoxThresh)
                }
                assertDetectedBoxesMatchBaseline(boxes, testCase.expectedBoxes)
            } finally {
                image.close()
            }
        }
    }

    @Test
    fun testDetectTextKeepsExplicitDetectionSessionInMemory() = runTest {
        val bytes = loadTestResourceBytes(defaultDetectionTestCase().imagePath)
        val detectionModel = CountingDetectionModel()

        val firstBoxes = detectionService.detectText(bytes, detectionModel)
        val secondBoxes = detectionService.detectText(bytes, detectionModel)

        assertThat(firstBoxes).isNotEmpty()
        assertThat(secondBoxes).isNotEmpty()
        assertThat(detectionModel.modelLoadCount).isEqualTo(1)
    }

    @Test
    fun testDetectTextLoadEachTimeCreatesNewDetectionSession() = runTest {
        val bytes = loadTestResourceBytes(defaultDetectionTestCase().imagePath)
        val detectionModel = CountingDetectionModel()
        val localService = createPaddleOcrDetectionService(
            detectionModel = detectionModel,
            detectionModelCachePolicy = DetectionModelCachePolicy.LOAD_EACH_TIME,
        )

        try {
            val firstBoxes = localService.detectText(bytes, detectionModel)
            val secondBoxes = localService.detectText(bytes, detectionModel)

            assertThat(firstBoxes).isNotEmpty()
            assertThat(secondBoxes).isNotEmpty()
        } finally {
            localService.close()
        }

        assertThat(detectionModel.modelLoadCount).isEqualTo(2)
    }

    @Test
    fun testCloseRejectsFurtherDetectionRequests() = runTest {
        val bytes = loadTestResourceBytes(defaultDetectionTestCase().imagePath)
        val detectionModel = CountingDetectionModel()
        val localService = createPaddleOcrDetectionService(detectionModel = detectionModel)

        val boxes = localService.detectText(bytes, detectionModel)
        assertThat(boxes).isNotEmpty()

        localService.close()

        assertFailsWith<OCRClosedException> {
            localService.detectText(bytes, detectionModel)
        }
        assertThat(detectionModel.modelLoadCount).isEqualTo(1)
    }

    protected fun loadDetectionTestCases(): List<DetectionTestImageCase> {
        val cases = listTestResourceDirectories(OCR_TEST_CASES_PATH).map { casePath ->
            DetectionTestImageCase(
                directoryPath = casePath,
                imagePath = "$casePath/image.png",
                expectedBoxes = loadOptionalBoxes("$casePath/boxes.txt"),
            )
        }
        assertThat(cases).isNotEmpty()
        return cases
    }

    private fun defaultDetectionTestCase(): DetectionTestImageCase = loadDetectionTestCases().first()

    private fun loadOptionalBoxes(path: String): List<ExpectedTextBox> {
        return runCatching { loadTestResourceBytes(path).decodeToString() }
            .getOrNull()
            ?.let(::parseExpectedBoxes)
            .orEmpty()
    }

    private fun parseExpectedBoxes(text: String): List<ExpectedTextBox> {
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val points = line.split(Regex("\\s+"))
                    .map { point ->
                        val coordinates = point.split(",")
                        BoxPoint(coordinates[0].toInt(), coordinates[1].toInt())
                    }
                ExpectedTextBox(points)
            }
            .toList()
    }

    private fun assertDetectedBoxesMatchBaseline(
        actualBoxes: List<DetectedResults>,
        expectedBoxes: List<ExpectedTextBox>,
    ) {
        if (expectedBoxes.isEmpty()) return

        assertThat(actualBoxes.size).isEqualTo(expectedBoxes.size)
        actualBoxes.zip(expectedBoxes).forEach { (actual, expected) ->
            actual.points.zip(expected.points).forEach { (actualPoint, expectedPoint) ->
                assertTrue(abs(actualPoint.x - expectedPoint.x) <= BOX_COORDINATE_TOLERANCE)
                assertTrue(abs(actualPoint.y - expectedPoint.y) <= BOX_COORDINATE_TOLERANCE)
            }
        }
    }
}

data class DetectionTestImageCase(
    val directoryPath: String,
    val imagePath: String,
    val expectedBoxes: List<ExpectedTextBox>,
)

data class ExpectedTextBox(
    val points: List<BoxPoint>,
)

internal class CountingDetectionModel(
    override val id: String = "counting-base-detection-model",
    private val delegate: DetectionModel = BaseDetectionModel,
) : DetectionModel by delegate {

    var modelLoadCount: Int = 0
        private set

    override suspend fun loadModelBytes(): ByteArray {
        modelLoadCount += 1
        return delegate.loadModelBytes()
    }
}

internal const val OCR_TEST_CASES_PATH = "ocr"
private const val BOX_COORDINATE_TOLERANCE = 8
