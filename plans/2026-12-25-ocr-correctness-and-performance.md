# OCR correctness, native ownership and performance

Starting point: `26f74b8` (13 modules). The [last green build](https://github.com/ArthurKun21/kt-ocr-onnx/actions/runs/50387882184)
and [ABI check](https://github.com/ArthurKun21/kt-ocr-onnx/actions/runs/50387882204) at `52d4031`
cover identical source and build files. CI test steps took 33 s on Linux, 5 s on macOS, 46 s on
Windows and 172 s on the Android 35 emulator. Those include build overhead and possible cache hits.

## Audit baseline

- 25 test declarations. The sole shared 301 × 52 image checks `Gate of Skye` and `Lv` with no
  expected boxes. At height ≤96 combined OCR skips detection. Direct detection tests use a stale
  0.6 threshold; the v6 model accepts scores ≥0.45.
- All five ONNX graphs take `x`. Detection ends in sigmoid. Recognition ends in softmax with
  18,710 (v6), 18,385 (v5) and 11,947 (Korean v5) classes matching dictionary + blank + space.
  Default model files total about 29.6 MiB. No recorded inference or native memory benchmarks.
- At 960 × 960, detection reads 2,764,800 pixels including repeated channel reads, creates as many
  JVM indexers, and issues another 1,843,200 Android mask/map writes. A float input is 10.55 MiB
  before ORT's heap-to-direct copy. A 4032 × 3024 BGR + RGB pair occupies 69.77 MiB.
- The engines close session options before sessions, race initialization against close and can lose
  cleanup on cancellation. Managers release the cache lock before use without tracking requests.
  Services synchronously wait for suspended work. A caller thread needed to resume it can deadlock.
- OpenCV exceptions, cancelled decode handoffs and truncated contour lists skip releases.
  Android Bitmap supplies RGBA while detection assumes BGRA. Recognition assumes BGR Mats.
  Constructor defaults vary by overload and receiver type. Published classifiers depend on build OS.

## Ordered, independently verifiable changes

0. **Characterization (three API test suites and shared assets).** Exercise actual multiline
   detection/cropping, colored, rotated, blank, large and Korean inputs, fallback and crop cleanup,
   bundled models and both cache policies. Capture JVM timing and memory before production edits.
   Risk: platform variance. Review expected text, points and tolerances; verify real detector calls.
1. **ORT ownership (both runtimes).** Retain options through session close, borrow the environment,
   clean up failed creation and preserve cancellation. Verify close order and exactly-once release,
   partial failures, all model loads and cache counts. Risk: double closure or hidden errors.
2. **Shutdown (managers, engines, all services).** Admit work atomically, reject after close, allow
   previously admitted work to finish, release on last exit including cancellation. Avoid waiting
   for caller-thread continuations. Verify simultaneous first use, close during load/inference and
   between crops, cancellation, repeated close and transient failure recovery with barriers. Risks:
   observable shutdown timing, lock ordering and unintended serialization.
3. **OpenCV ownership (core and runtimes).** Scope decode, conversion, perspective, geometry,
   indexers, masks, contours and ROI lifetimes. Release skipped candidates. Keep caller Mat, Bitmap
   and Source borrowed. Verify cancellation, failure paths, rotation, dense input, repeated use,
   caller survival and steady-state memory. Risk: invalidating borrowed views or returned outputs.
4. **Correctness (core, API modules and runtimes).** Normalize channel order and supported formats,
   check Android initialization, honor constructor and explicit model choices, validate model output
   and dictionaries, map input errors, remove OCR text logging and move blocking work off caller
   threads. Verify input parity, custom models, invalid data and ABI. Risks: altered Bitmap results,
   custom model compatibility and default argument dispatch.
5. **Distribution (build logic, API modules, CI).** Inspect POM/module metadata, separate host-only
   test natives from portable distribution, verify Mat compile visibility, Android host tests, CI
   paths and publication descriptions. Consume one publication on Linux, Windows and macOS where
   available. Risks: increased downloads and dependency resolution changes.
6. **Measured performance (imaging and both runtimes).** Benchmark single-pass normalization,
   one JVM indexer or bulk Android rows, bulk mask writes, direct tensor buffers and earlier source
   release. Check NCHW values, non-contiguous input, boxes, scores, text and memory. Keep improvements
   supported by evidence. Risks: channel/stride errors, rounding changes and direct memory retention.
7. **Simplification (shared code, runtime and build conventions).** Consolidate proven duplication
   in lifecycle, geometry, resize and orchestration; remove unused scopes and dependencies where
   compatible. Document ownership. Verify independent artifacts, ABI, lint and characterization
   tests. Avoid new abstractions without multiple users.

## Validation protocol

Run all three JVM suites, Android compilation, host and available connected tests, `spotlessCheck`
and all four `checkKotlinAbi` tasks. Inspect intentional ABI changes individually. Benchmark on
the same machine and inputs: cold initialization separately, five warm-ups, ≥30 timed samples,
median/p95, repeated 100–1,000 request memory checks and 1/2/4 callers. Track heap, RSS, direct
memory and native allocations separately. Use physical Android hardware for device memory claims.
Record limitations and changes to the plan with the results.

Defer model retuning, execution providers, parallel inference, batching, buffer pools, automatic
cache eviction, new frameworks and restructuring modules unless measurements justify them.
