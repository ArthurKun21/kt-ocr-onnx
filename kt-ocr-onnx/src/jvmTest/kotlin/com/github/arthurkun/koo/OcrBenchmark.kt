package com.github.arthurkun.koo

import com.github.arthurkun.koo.detection.DetectionModelCachePolicy
import com.github.arthurkun.koo.recognition.RecognitionModelCachePolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.bytedeco.javacpp.Pointer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.time.measureTime

/** Opt in with OCR_BENCHMARK=30 and run jvmTest with --tests '*OcrBenchmark'. */
class OcrBenchmark {
    @Test
    fun measurePipeline() {
        val samples = System.getenv("OCR_BENCHMARK")?.toIntOrNull() ?: return
        require(samples > 0)
        val callers = System.getenv("OCR_CALLERS")?.toInt() ?: 1
        require(callers > 0)
        val reload = System.getenv("OCR_RELOAD") == "true"
        val lines = resource("pipeline/lines.png")
        val small = resource("ocr/noble-phantasm-en/image.png")
        val large = page(lines, 960, 960)
        println("samples=$samples callers=$callers reload=$reload java=${System.getProperty("java.version")}")
        runBlocking {
            PaddleOcrService(
                recognitionModelCachePolicy = if (reload) {
                    RecognitionModelCachePolicy.LOAD_EACH_TIME
                } else {
                    RecognitionModelCachePolicy.KEEP_IN_MEMORY
                },
                detectionModelCachePolicy = if (reload) {
                    DetectionModelCachePolicy.LOAD_EACH_TIME
                } else {
                    DetectionModelCachePolicy.KEEP_IN_MEMORY
                },
            ).use { service ->
                println("cold=${measureTime { service.detectAndRecognizeText(lines) }}")
                suspend fun measure(label: String, request: suspend () -> Unit) {
                    suspend fun group() = coroutineScope {
                        List(callers) { async { request() } }.awaitAll()
                    }
                    repeat(5) { group() }
                    val times = List(samples) { index ->
                        val elapsed = measureTime { group() }
                        if ((index + 1) % 25 == 0) memory("$label ${index + 1}")
                        elapsed
                    }.sorted()
                    println("$label p50=${times[(samples - 1) / 2]} p95=${times[ceil(samples * 0.95).toInt() - 1]}")
                }
                measure("recognize") { service.recognizeText(small) }
                measure("pipeline") { service.detectAndRecognizeText(lines) }
                measure("detect960") { service.detectText(large) }
                if (System.getenv("OCR_LARGE") == "true") {
                    val hd = page(lines, 1920, 1080, columns = 4, rows = 4)
                    val photoSize = page(lines, 4032, 3024, columns = 4, rows = 4)
                    measure("detect1080p") { service.detectText(hd) }
                    measure("detect12MP") { service.detectText(photoSize) }
                    measure("densePipeline") { service.detectAndRecognizeText(hd) }
                }
            }
            memory("closed")
        }
    }

    private fun resource(path: String) = checkNotNull(javaClass.classLoader.getResourceAsStream(path))
        .use { it.readBytes() }

    private fun page(bytes: ByteArray, width: Int, height: Int, columns: Int = 1, rows: Int = 1): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val tile = ImageIO.read(bytes.inputStream())
        val graphics = image.createGraphics()
        try {
            graphics.fillRect(0, 0, width, height)
            for (x in 0 until columns) {
                for (y in 0 until rows) {
                    graphics.drawImage(tile, x * width / columns, y * height / rows, null)
                }
            }
        } finally {
            graphics.dispose()
        }
        return ByteArrayOutputStream().use { out ->
            ImageIO.write(image, "png", out)
            out.toByteArray()
        }
    }

    private fun memory(label: String) {
        val heap = ManagementFactory.getMemoryMXBean().heapMemoryUsage
        val direct = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean::class.java)
            .first { it.name == "direct" }.memoryUsed
        val rss = if (System.getProperty("os.name").startsWith("Windows")) {
            "n/a"
        } else {
            ProcessBuilder("ps", "-o", "rss=", "-p", ProcessHandle.current().pid().toString())
                .start().inputReader().use { it.readText().trim() }
        }
        // The JVM direct pool omits NIO views of JavaCPP allocations. Neither counter measures
        // OpenCV pixel storage or the ONNX Runtime CPU arena; use a native trace for those.
        val collections = ManagementFactory.getGarbageCollectorMXBeans().sumOf { it.collectionCount }
        println(
            "$label heapBytes=${heap.used} committedBytes=${heap.committed} directBytes=$direct " +
                "javaCppBytes=${Pointer.totalBytes()} collections=$collections rssKiB=$rss",
        )
    }
}
