import com.github.arthurkun.koo.PaddleOcrService
import kotlinx.coroutines.runBlocking
import org.bytedeco.opencv.global.opencv_imgcodecs.imread
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class PublishedOcrTest {
    @Test
    fun loadNativesAndRecognizeLines() = runBlocking {
        val image = File("../../kt-ocr-onnx/src/sharedTestAssets/pipeline/lines.png")
        imread(image.absolutePath).use { mat ->
            check(!mat.empty())
            PaddleOcrService().use { service ->
                val results = service.detectAndRecognizeText(mat)
                assertEquals(listOf("NORTH", "SOUTH"), results.map { it.text })
            }
        }
    }
}
