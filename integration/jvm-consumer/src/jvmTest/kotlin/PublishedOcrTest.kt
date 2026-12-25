import com.github.arthurkun.koo.PaddleOcrService
import kotlinx.coroutines.runBlocking
import org.bytedeco.opencv.global.opencv_imgcodecs.imread
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PublishedOcrTest {
    @Test
    fun publicationIncludesEachDesktopRuntimeIndependentOfBuildHost() {
        val platforms = listOf("linux-arm64", "linux-x86_64", "macosx-arm64", "macosx-x86_64", "windows-x86_64")
        val libraries = mapOf("opencv" to "opencv_core", "javacpp" to "javacpp", "openblas" to "openblas")
        for (platform in platforms) {
            for ((module, library) in libraries) {
                val binary = when {
                    platform.startsWith("windows") -> "jni$library.dll"
                    platform.startsWith("macosx") -> "libjni$library.dylib"
                    else -> "libjni$library.so"
                }
                val path = "org/bytedeco/$module/$platform/$binary"
                assertNotNull(javaClass.classLoader.getResource(path), path)
            }
        }
    }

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
