package com.github.arthurkun.koo

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.detection.base.BaseDetectionModel
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import com.github.arthurkun.koo.recognition.base.BaseRecognitionModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(InternalKtOcrONNXApi::class)
abstract class PaddleOcrServiceTestBase {

    abstract fun loadTestResourceBytes(path: String): ByteArray

    abstract fun listTestResourceDirectories(path: String): List<String>

    protected abstract fun createPaddleOcrService(
        recognitionModel: RecognitionModel = BaseRecognitionModel,
        recognitionModelCachePolicy: RecognitionModelCachePolicy = RecognitionModelCachePolicy.KEEP_IN_MEMORY,
        detectionModel: DetectionModel = BaseDetectionModel,
        detectionModelCachePolicy: DetectionModelCachePolicy = DetectionModelCachePolicy.KEEP_IN_MEMORY,
    ): OcrApi

    protected lateinit var paddleOcrService: OcrApi

    @BeforeTest
    open fun setUp() {
        initOpenCV()
        paddleOcrService = createPaddleOcrService()
    }

    @AfterTest
    open fun tearDown() {
        paddleOcrService.close()
    }

    @Test
    fun detectAndRecognizeTwoColoredLinesInOrder() = runTest {
        val model = CountingDetectionModel()
        val results = paddleOcrService.detectAndRecognizeText(
            loadTestResourceBytes("pipeline/lines.png"),
            detectionModel = model,
        )
        assertThat(model.modelLoadCount).isEqualTo(1)
        assertThat(results.map { it.text }).isEqualTo(listOf("NORTH", "SOUTH"))
        results.forEach {
            assertTrue(it.score in 0.7f..1f)
            assertTrue(it.box.score in BaseDetectionModel.detBoxThresh..1f)
            assertThat(it.box.points.size).isEqualTo(4)
        }
        assertDetectedBoxesMatchBaseline(
            results.map { it.box },
            parseExpectedBoxes(
                """
                38,16 161,16 161,48 38,48
                98,109 220,109 220,141 98,141
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun testDetectAndRecognizeTextFromTestImage() = runTest {
        for (testCase in loadOcrTestCases()) {
            val bytes = loadTestResourceBytes(testCase.imagePath)
            val results = paddleOcrService.detectAndRecognizeText(bytes)
            assertRecognizedTextMatchesBaseline(results, testCase)
            assertDetectedBoxesMatchBaseline(results.map { it.box }, testCase.expectedBoxes)
        }
    }

    @Test
    fun configuredModelsAreDefaultsAndCanBeExplicitlyOverridden() = runTest {
        val bytes = loadTestResourceBytes("pipeline/lines.png")
        val detector = CountingDetectionModel()
        val recognizer = CountingRecognitionModel()
        val api = createPaddleOcrService(
            detectionModel = detector,
            recognitionModel = recognizer,
            detectionModelCachePolicy = DetectionModelCachePolicy.LOAD_EACH_TIME,
            recognitionModelCachePolicy = RecognitionModelCachePolicy.LOAD_EACH_TIME,
        )
        api.use {
            api.detectAndRecognizeText(bytes)
            assertThat(detector.modelLoadCount).isEqualTo(1)
            assertThat(recognizer.modelLoadCount).isEqualTo(1)
            val source = Buffer().apply { write(bytes) }
            api.detectAndRecognizeText(source, recognitionModel = BaseRecognitionModel)
            assertThat(detector.modelLoadCount).isEqualTo(2)
            assertThat(recognizer.modelLoadCount).isEqualTo(1)
            api.detectAndRecognizeText(bytes, detectionModel = BaseDetectionModel)
            assertThat(detector.modelLoadCount).isEqualTo(2)
            assertThat(recognizer.modelLoadCount).isEqualTo(2)
        }
        val source = Buffer().apply { write(bytes) }
        assertFailsWith<OCRClosedException> { api.recognizeText(source) }
        assertThat(source.size).isEqualTo(bytes.size.toLong())
        assertFailsWith<OCRClosedException> { api.detectText("missing/closed.png") }
        assertFailsWith<OCRIOException> { paddleOcrService.detectText("missing/unknown.png") }
    }

    @Test
    fun closeDuringLoadLetsAdmittedPipelineFinishForBothPolicies() = runTest {
        val bytes = loadTestResourceBytes("pipeline/lines.png")
        for (policy in DetectionModelCachePolicy.entries) {
            val entered = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val detector = object : DetectionModel by BaseDetectionModel {
                override suspend fun loadModelBytes(): ByteArray {
                    entered.complete(Unit)
                    resume.await()
                    return BaseDetectionModel.loadModelBytes()
                }
            }
            val service = createPaddleOcrService(
                detectionModelCachePolicy = policy,
                recognitionModelCachePolicy = RecognitionModelCachePolicy.valueOf(policy.name),
            )
            val request = async { service.detectAndRecognizeText(bytes, detectionModel = detector) }
            try {
                entered.await()
                service.close()
                assertFailsWith<OCRClosedException> { service.recognizeText(bytes) }
            } finally {
                resume.complete(Unit)
                service.close()
            }
            assertThat(request.await().map { it.text }).isEqualTo(listOf("NORTH", "SOUTH"))
        }
    }

    @Test
    fun cancelledAndFailedLoadsAreRetriedAndConcurrentCallsShareOneSession() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val entered = CompletableDeferred<Unit>()
        var attempts = 0
        val model = object : RecognitionModel by BaseRecognitionModel {
            override suspend fun loadModelBytes(): ByteArray {
                when (++attempts) {
                    1 -> {
                        entered.complete(Unit)
                        kotlinx.coroutines.awaitCancellation()
                    }

                    2 -> error("temporary load failure")
                }
                return BaseRecognitionModel.loadModelBytes()
            }
        }
        val cancelled = async { paddleOcrService.recognizeText(bytes, model) }
        entered.await()
        cancelled.cancelAndJoin()
        assertFailsWith<OCRInitializationException> { paddleOcrService.recognizeText(bytes, model) }
        val results = List(4) { async { paddleOcrService.recognizeText(bytes, model) } }.awaitAll()
        results.forEach { assertThat(it.text).contains("Gate of Skye") }
        assertThat(attempts).isEqualTo(3)
    }

    @Test
    fun emptyAndMismatchedDictionariesFailExplicitly() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        fun dictionary(text: String) = object : RecognitionModel by BaseRecognitionModel {
            override val id = "dictionary-$text"
            override suspend fun loadDictionaryBytes(): ByteArray = text.encodeToByteArray()
        }
        assertFailsWith<OCRInitializationException> { paddleOcrService.recognizeText(bytes, dictionary("")) }
        assertFailsWith<OCRModelOutputException> { paddleOcrService.recognizeText(bytes, dictionary("A")) }
    }

    @Test
    fun failedSessionCreationDoesNotAffectOtherModels() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val service = createPaddleOcrService()
        try {
            assertFailsWith<OCRInitializationException> { service.detectText(bytes, InvalidDetector) }
            assertFailsWith<OCRInitializationException> { service.recognizeText(bytes, InvalidRecognizer) }
            assertThat(service.detectText(bytes)).isNotEmpty()
            assertThat(service.recognizeText(bytes).text).contains("Gate of Skye")
        } finally {
            service.close()
            service.close()
        }
    }

    @Test
    fun testDetectAndRecognizeTextInvalidBytesThrows() = runTest {
        val invalidBytes = byteArrayOf(0x00, 0x11, 0x22, 0x33)

        assertFailsWith<OCRImageDecodeException> {
            paddleOcrService.detectAndRecognizeText(invalidBytes)
        }
    }

    @Test
    fun testDetectTextKeepsExplicitDetectionSessionInMemory() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val detectionModel = CountingDetectionModel()

        val firstBoxes = paddleOcrService.detectText(bytes, detectionModel)
        val secondBoxes = paddleOcrService.detectText(bytes, detectionModel)

        assertThat(firstBoxes).isNotEmpty()
        assertThat(secondBoxes).isNotEmpty()
        assertThat(detectionModel.modelLoadCount).isEqualTo(1)
    }

    @Test
    fun testDetectTextLoadEachTimeCreatesNewDetectionSession() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val detectionModel = CountingDetectionModel()
        val localService = createPaddleOcrService(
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

    protected fun assertRecognizedTextMatchesBaseline(
        results: List<OcrResult>,
        testCase: OcrTestImageCase = defaultOcrTestCase(),
    ) {
        assertThat(results).isNotEmpty()
        val combinedText = results.joinToString(" ") { it.text }
        val normalized = combinedText.replace(Regex("\\s+"), " ").trim()
        assertThat(normalized).isNotEmpty()
        testCase.expectedTextLines.forEach { expectedText ->
            assertThat(normalized).contains(expectedText)
        }
    }

    protected fun loadOcrTestCases(): List<OcrTestImageCase> {
        val cases = listTestResourceDirectories(OCR_TEST_CASES_PATH).map { casePath ->
            OcrTestImageCase(
                directoryPath = casePath,
                imagePath = "$casePath/image.png",
                expectedTextLines = loadOptionalTextLines("$casePath/text.txt"),
                expectedBoxes = loadOptionalBoxes("$casePath/boxes.txt"),
            )
        }
        assertThat(cases).isNotEmpty()
        return cases
    }

    protected fun defaultOcrTestCase(): OcrTestImageCase = loadOcrTestCases().first()

    private fun loadOptionalTextLines(path: String): List<String> {
        val text = runCatching { loadTestResourceBytes(path).decodeToString() }.getOrNull()
        val lines = text
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toList()
            .orEmpty()
        return lines.ifEmpty { DEFAULT_EXPECTED_TEXT_LINES }
    }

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

data class OcrTestImageCase(
    val directoryPath: String,
    val imagePath: String,
    val expectedTextLines: List<String>,
    val expectedBoxes: List<ExpectedTextBox>,
)

data class ExpectedTextBox(
    val points: List<BoxPoint>,
)

internal class CountingRecognitionModel(
    override val id: String = "counting-base-recognition-model",
    private val delegate: RecognitionModel = BaseRecognitionModel,
) : RecognitionModel by delegate {

    var modelLoadCount: Int = 0
        private set

    var dictionaryLoadCount: Int = 0
        private set

    override suspend fun loadModelBytes(): ByteArray {
        modelLoadCount += 1
        return delegate.loadModelBytes()
    }

    override suspend fun loadDictionaryBytes(): ByteArray {
        dictionaryLoadCount += 1
        return delegate.loadDictionaryBytes()
    }
}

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
internal val DEFAULT_EXPECTED_TEXT_LINES: List<String> = listOf("Gate of Skye", "Lv")
private const val BOX_COORDINATE_TOLERANCE = 8
