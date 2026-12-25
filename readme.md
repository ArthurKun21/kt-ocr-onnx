# Kt-OCR-ONNX

Kotlin Multiplatform OCR for JVM and Android, based on [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR)
models converted to ONNX. The default models are PP-OCRv6 small. Detection, recognition and
legacy PP-OCRv5 models are also available as separate artifacts.

## Using a service

```kotlin
// In a suspending function on JVM. On Android use PaddleOcrService(context).
PaddleOcrService().use { service ->
    val lines = service.detectAndRecognizeText(encodedImageBytes)
    // Use lines in reading order.
}
```

- Reuse a service for repeated OCR. `KEEP_IN_MEMORY` keeps one session per model ID in each
  engine; assign a unique, stable ID to each custom model and configuration. `LOAD_EACH_TIME`
  creates a fresh engine for each request. Failed initialization can be retried on the next call.
  A cached detector also reuses its largest input buffer (up to 10.55 MiB for default settings).
  The JVM detector releases its native buffer when it grows or the engine closes.
- Omitting a model uses the service constructor's selection. Supplying one explicitly overrides
  that selection for the call. The same rules apply through the API interfaces.
- `close()` rejects new OCR requests. Work already admitted to the engines may finish. The last
  active request then releases the sessions. Cancel the calling coroutine to cancel a request;
  already running native calls may finish before cancellation is delivered.
- The service borrows a caller's `Mat`, `Bitmap` or `Source`. Keep inputs valid and unmodified
  until the call returns. A `Source` is read to the end and remains caller-owned. The service closes
  streams it opens itself. File, URI and source overloads read encoded bytes into memory.
- OpenCV Mats use grayscale, BGR or BGRA channel order and 8-bit unsigned or 32-bit float samples
  in the 0–255 range. Android Bitmap conversion uses RGBA. The Android service loads OpenCV during
  construction. Initialize OpenCV first if you create your own Android `Mat` before the service.
- Recognition expects one text line. Combined OCR treats images up to 96 pixels high as a single
  line. For taller images it falls back to the whole image if detection or crop recognition yields
  no usable text.

## Verification

Run `./gradlew jvmTest` for the JVM tests. With an Android test device available, run the
`connectedAndroidDeviceTest` tasks for `:kt-ocr-onnx`, `:kt-ocr-onnx-detection` and
`:kt-ocr-onnx-recognition`.

For a local timing sample, run `OCR_BENCHMARK=30 ./gradlew :kt-ocr-onnx:jvmTest --tests '*OcrBenchmark'`.
`OCR_CALLERS` sets the number of concurrent requests per sample. `OCR_RELOAD=true` selects per-request
loading. `OCR_LARGE=true` adds synthetic 1080p, 12 MP and dense text workloads.
The test XML in `kt-ocr-onnx/build/test-results/jvmTest/` includes cold and warm timings
and periodic process memory samples. `javaCppBytes` includes the detector workspace. The JVM's
`directBytes` counter excludes that native allocation. See the [native memory profile](docs/jvm-native-memory.md)
for the distinction between live allocations, physical footprint and RSS.

The published JVM library includes JavaCPP, OpenBLAS and OpenCV natives for Windows x86-64,
macOS arm64/x86-64 and Linux arm64/x86-64. Local project tests resolve only the host natives.
The independent consumer in `integration/jvm-consumer` exercises the published library using
both Gradle module metadata and Maven POMs; see the desktop CI job for the isolated repository setup.

## Resources

[PaddleOCR v6 Documentation](https://www.paddleocr.ai/latest/en/version3.x/pipeline_usage/OCR.html)
