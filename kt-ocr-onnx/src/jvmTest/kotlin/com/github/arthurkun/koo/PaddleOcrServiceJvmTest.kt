package com.github.arthurkun.koo

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.detection.v5.base.V5BaseDetectionModel
import com.github.arthurkun.koo.imaging.NativeMat
import com.github.arthurkun.koo.imaging.cropPerspective
import com.github.arthurkun.koo.imaging.withRgbCvImageFromByteArray
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import com.github.arthurkun.koo.recognition.v5.base.V5BaseRecognitionModel
import com.github.arthurkun.koo.recognition.v5.kr.V5KrRecognitionModel
import kotlinx.coroutines.test.runTest
import org.bytedeco.opencv.global.opencv_core.CV_8UC2
import org.bytedeco.opencv.global.opencv_core.CV_8UC3
import org.bytedeco.opencv.global.opencv_core.ROTATE_90_CLOCKWISE
import org.bytedeco.opencv.global.opencv_core.rotate
import org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGR2BGRA
import org.bytedeco.opencv.global.opencv_imgproc.cvtColor
import org.bytedeco.opencv.opencv_core.Mat
import org.bytedeco.opencv.opencv_core.Scalar
import java.nio.file.Files
import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(InternalKtOcrONNXApi::class)
class PaddleOcrServiceJvmTest : PaddleOcrServiceTestBase() {

    override fun createPaddleOcrService(
        recognitionModel: RecognitionModel,
        recognitionModelCachePolicy: RecognitionModelCachePolicy,
        detectionModel: DetectionModel,
        detectionModelCachePolicy: DetectionModelCachePolicy,
    ): OcrApi {
        return PaddleOcrService(
            recognitionModel = recognitionModel,
            recognitionModelCachePolicy = recognitionModelCachePolicy,
            detectionModel = detectionModel,
            detectionModelCachePolicy = detectionModelCachePolicy,
        )
    }

    override fun loadTestResourceBytes(path: String): ByteArray {
        val inputStream = requireNotNull(
            Thread.currentThread().contextClassLoader?.getResourceAsStream(path),
        ) {
            "Test resource not found: $path"
        }

        return inputStream.use { it.readBytes() }
    }

    override fun listTestResourceDirectories(path: String): List<String> {
        val resource = requireNotNull(Thread.currentThread().contextClassLoader?.getResource(path)) {
            "Test resource directory not found: $path"
        }
        val directory = Paths.get(resource.toURI())
        return Files.list(directory).use { paths ->
            paths
                .filter { Files.isDirectory(it) }
                .map { "$path/${it.fileName}" }
                .sorted()
                .toList()
        }
    }

    @Test
    fun bundledLegacyModels() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val boxes = paddleOcrService.detectText(bytes, V5BaseDetectionModel)
        assertTrue(boxes.isNotEmpty())
        val english = paddleOcrService.recognizeText(bytes, V5BaseRecognitionModel)
        assertTrue("Gate of Skye" in english.text)
        val korean = paddleOcrService.recognizeText(loadTestResourceBytes("pipeline/korean.png"), V5KrRecognitionModel)
        assertThat(korean.text.trim()).isEqualTo("안녕하세요")
    }

    @Test
    fun closingBetweenCropsKeepsThePipelineAlive() = runTest {
        val bytes = loadTestResourceBytes("pipeline/lines.png")
        val recognition = CountingRecognitionModel()
        var crops = 0
        lateinit var runtime: OcrRuntime
        runtime = OcrRuntime(
            DetectionModelCachePolicy.KEEP_IN_MEMORY,
            RecognitionModelCachePolicy.KEEP_IN_MEMORY,
            ::PaddleOcrDetection,
        ) { image, box ->
            if (++crops == 2) runtime.close()
            image.cropPerspective(box)
        }
        runtime.use {
            val results = runtime.detectAndRecognize(CountingDetectionModel(), recognition) { process ->
                withRgbCvImageFromByteArray(bytes, block = process)
            }
            assertThat(results.map { it.text }).isEqualTo(listOf("NORTH", "SOUTH"))
            assertThat(recognition.modelLoadCount).isEqualTo(1)
            assertFailsWith<OCRClosedException> { runtime.checkOpen() }
        }
    }

    @Test
    fun configuredModelsThroughMatAndFileOverloads() = runTest {
        val bytes = loadTestResourceBytes("pipeline/lines.png")
        val file = Files.createTempFile("ocr-lines", ".png")
        try {
            Files.write(file, bytes)
            val detector = CountingDetectionModel()
            val recognizer = CountingRecognitionModel()
            PaddleOcrService(
                recognitionModel = recognizer,
                detectionModel = detector,
                detectionModelCachePolicy = DetectionModelCachePolicy.LOAD_EACH_TIME,
                recognitionModelCachePolicy = RecognitionModelCachePolicy.LOAD_EACH_TIME,
            ).use { service ->
                val api: JvmOcrApi = service
                NativeMat.fromByteArray(bytes, true).use { image ->
                    val actual = service.detectAndRecognizeText(image.mat)
                    assertThat(api.detectAndRecognizeText(image.mat)).isEqualTo(actual)
                    assertThat(api.detectAndRecognizeText(file.toString())).isEqualTo(actual)
                    assertThat(api.detectAndRecognizeText(kotlinx.io.files.Path(file.toString()))).isEqualTo(actual)
                }
                assertThat(detector.modelLoadCount).isEqualTo(4)
                assertThat(recognizer.modelLoadCount).isEqualTo(4)
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun recognitionConvertsGrayscaleAndBgraAndRejectsTwoChannels() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val api = paddleOcrService as JvmOcrApi
        NativeMat.fromByteArray(bytes, false).use { gray ->
            assertTrue("Gate of Skye" in api.recognizeText(gray.mat).text)
            assertThat(gray.mat.channels()).isEqualTo(1)
        }
        NativeMat.fromByteArray(bytes, true).use { color ->
            Mat().use { bgra ->
                cvtColor(color.mat, bgra, COLOR_BGR2BGRA)
                assertThat(api.recognizeText(bgra).text).isEqualTo(api.recognizeText(color.mat).text)
                assertThat(bgra.channels()).isEqualTo(4)
            }
        }
        Mat(48, 100, CV_8UC2).use { unsupported ->
            assertFailsWith<OCRImageProcessingException> { api.recognizeText(unsupported) }
            assertTrue(!unsupported.empty())
        }
    }

    @Test
    fun tallPerspectiveCropRestoresHorizontalText() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        NativeMat.fromByteArray(bytes, true).use { original ->
            NativeMat(tag = "rotated").use { vertical ->
                rotate(original.mat, vertical.mat, ROTATE_90_CLOCKWISE)
                vertical.cropPerspective(wholeImageBox(vertical)).use { crop ->
                    assertThat(crop.width).isEqualTo(original.width)
                    assertThat(crop.height).isEqualTo(original.height)
                    val result = (paddleOcrService as JvmOcrApi).recognizeText(crop.mat)
                    assertTrue("Gate of Skye" in result.text)
                    assertTrue(!crop.isEmpty())
                }
                assertTrue(!vertical.isEmpty())
            }
        }
    }

    @Test
    fun blankImageHasNoDetectionsAndRemainsUsable() = runTest {
        Scalar(255.0, 255.0, 255.0, 0.0).use { white ->
            Mat(128, 256, CV_8UC3, white).use { blank ->
                val boxes = (paddleOcrService as JvmOcrApi).detectText(blank)
                assertTrue(boxes.isEmpty())
                assertTrue(!blank.empty())
            }
        }
    }

    @Test
    fun testDetectAndRecognizeTextMatUsesDefaultRecognitionModel() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val image = NativeMat.fromByteArray(bytes, isColor = true, tag = "jvm-test")

        try {
            val results = (paddleOcrService as JvmOcrApi).detectAndRecognizeText(image.mat)
            assertRecognizedTextMatchesBaseline(results)
        } finally {
            image.close()
        }
    }

    @Test
    fun testDetectAndRecognizeTextMatUsesExplicitRecognitionSession() = runTest {
        val bytes = loadTestResourceBytes(defaultOcrTestCase().imagePath)
        val recognitionModel = CountingRecognitionModel()
        val image = NativeMat.fromByteArray(bytes, isColor = true, tag = "jvm-test")

        try {
            val results = (paddleOcrService as JvmOcrApi).detectAndRecognizeText(image.mat, recognitionModel)
            assertRecognizedTextMatchesBaseline(results)
            assertThat(recognitionModel.modelLoadCount).isEqualTo(1)
            assertThat(recognitionModel.dictionaryLoadCount).isEqualTo(1)
        } finally {
            image.close()
        }
    }
}
