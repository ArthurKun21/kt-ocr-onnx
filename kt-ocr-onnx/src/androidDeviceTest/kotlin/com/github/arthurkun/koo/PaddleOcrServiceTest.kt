package com.github.arthurkun.koo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotNull
import com.github.arthurkun.koo.detection.DetectionModel
import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.imaging.withRgbCvImageFromBitmap
import com.github.arthurkun.koo.recognition.RecognitionModel
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileNotFoundException
import kotlin.test.assertFailsWith

@RunWith(AndroidJUnit4::class)
@OptIn(InternalKtOcrONNXApi::class)
class PaddleOcrServiceTest : PaddleOcrServiceTestBase() {
    companion object {
        private lateinit var context: Context

        @JvmStatic
        @BeforeClass
        fun setUpClass() {
            context = InstrumentationRegistry.getInstrumentation().targetContext
        }
    }

    override fun loadTestResourceBytes(path: String): ByteArray {
        return loadAndroidTestAssetBytes(path)
    }

    override fun listTestResourceDirectories(path: String): List<String> {
        return listAndroidTestAssetDirectories(path)
    }

    override fun createPaddleOcrService(
        recognitionModel: RecognitionModel,
        recognitionModelCachePolicy: RecognitionModelCachePolicy,
        detectionModel: DetectionModel,
        detectionModelCachePolicy: DetectionModelCachePolicy,
    ): OcrApi {
        return PaddleOcrService(
            platformContext = context,
            recognitionModel = recognitionModel,
            recognitionModelCachePolicy = recognitionModelCachePolicy,
            detectionModel = detectionModel,
            detectionModelCachePolicy = detectionModelCachePolicy,
        )
    }

    @Before
    override fun setUp() {
        paddleOcrService = createPaddleOcrService()
    }

    @After
    override fun tearDown() {
        super.tearDown()
    }

    @Test
    fun uriUsesConfiguredModelsAndRejectsClosedCallsBeforeReading() = runTest {
        val file = kotlin.io.path.createTempFile(context.cacheDir.toPath(), "lines", ".png").toFile()
        val detector = CountingDetectionModel()
        val recognizer = CountingRecognitionModel()
        val service: AndroidOcrApi = PaddleOcrService(context, recognizer, detectionModel = detector)
        val uri = Uri.fromFile(file)
        try {
            file.writeBytes(loadTestResourceBytes("pipeline/lines.png"))
            val lines = service.detectAndRecognizeText(uri)
            assertThat(lines.map { it.text }).isEqualTo(listOf("NORTH", "SOUTH"))
            assertThat(detector.modelLoadCount).isEqualTo(1)
            assertThat(recognizer.modelLoadCount).isEqualTo(1)
        } finally {
            service.close()
            file.delete()
        }
        assertFailsWith<OCRClosedException> { service.detectText(uri) }
        assertFailsWith<OCRIOException> { (paddleOcrService as AndroidOcrApi).detectText(uri) }
    }

    @Test
    fun bitmapColorOrderMatchesEncodedInput() = runTest {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        try {
            bitmap.setPixel(0, 0, android.graphics.Color.rgb(231, 40, 9))
            withRgbCvImageFromBitmap(bitmap) {
                assertThat(it.getPixel(0, 0).toList()).isEqualTo(listOf(231.0, 40.0, 9.0))
            }
            assertThat(bitmap.isRecycled).isEqualTo(false)
        } finally {
            bitmap.recycle()
        }
        val bytes = loadTestResourceBytes("pipeline/lines.png")
        val lines = loadImageBitmap("pipeline/lines.png")
        try {
            val api = paddleOcrService as AndroidOcrApi
            assertThat(api.detectText(lines).map { it.points }).isEqualTo(api.detectText(bytes).map { it.points })
            assertThat(api.detectAndRecognizeText(lines).map { it.text }).isEqualTo(listOf("NORTH", "SOUTH"))
        } finally {
            lines.recycle()
        }
    }

    @Test
    fun testDetectAndRecognizeTextFromTestImageBitmapUsesDefaultRecognitionModel() = runTest {
        val bitmap = loadImageBitmap(defaultOcrTestCase().imagePath)

        try {
            val results = (paddleOcrService as AndroidOcrApi).detectAndRecognizeText(bitmap)
            assertRecognizedTextMatchesBaseline(results)
            Log.i(TAG, "Recognized text: '${results.joinToString(" ") { it.text }}'")
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun testDetectAndRecognizeTextBitmapUsesExplicitRecognitionSession() = runTest {
        val bitmap = loadImageBitmap(defaultOcrTestCase().imagePath)
        val recognitionModel = CountingRecognitionModel()
        val bitmapService = PaddleOcrService(
            platformContext = context,
            recognitionModel = recognitionModel,
        )

        try {
            val results = (bitmapService as AndroidOcrApi).detectAndRecognizeText(bitmap, recognitionModel)
            assertRecognizedTextMatchesBaseline(results)
            assertThat(recognitionModel.modelLoadCount).isEqualTo(1)
            assertThat(recognitionModel.dictionaryLoadCount).isEqualTo(1)
            Log.i(TAG, "Recognized text: '${results.joinToString(" ") { it.text }}'")
        } finally {
            bitmapService.close()
            bitmap.recycle()
        }
    }

    private fun loadImageBitmap(path: String): Bitmap {
        val bytes = loadTestResourceBytes(path)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertThat(bitmap).isNotNull()
        assertThat(bitmap.width).isGreaterThan(0)
        assertThat(bitmap.height).isGreaterThan(0)
        return bitmap
    }
}

private const val TAG = "PaddleOcrServiceTest"
private const val COMPOSE_TEST_ASSET_PREFIX =
    "composeResources/com.github.arthurkun.koo.recognition.base.resources/files/"

private fun loadAndroidTestAssetBytes(path: String): ByteArray {
    val assets = InstrumentationRegistry.getInstrumentation().context.assets

    for (candidatePath in androidTestAssetCandidates(path)) {
        try {
            return assets.open(candidatePath).use { it.readBytes() }
        } catch (_: FileNotFoundException) {
            // Try the next candidate path.
        }
    }

    throw FileNotFoundException("Unable to open Android test asset for path '$path'.")
}

private fun androidTestAssetCandidates(path: String): List<String> {
    return listOf(
        "$COMPOSE_TEST_ASSET_PREFIX$path",
        path,
    ).distinct()
}

private fun listAndroidTestAssetDirectories(path: String): List<String> {
    val assets = InstrumentationRegistry.getInstrumentation().context.assets
    return androidTestAssetCandidates(path)
        .asSequence()
        .flatMap { root ->
            assets.list(root).orEmpty().asSequence().mapNotNull { child ->
                val childPath = "$root/$child"
                val originalPath = "$path/$child"
                if (assets.list(childPath).orEmpty().isNotEmpty()) originalPath else null
            }
        }
        .distinct()
        .sorted()
        .toList()
}
