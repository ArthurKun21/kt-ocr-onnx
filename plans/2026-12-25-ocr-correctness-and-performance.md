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

## Implementation decisions and evidence

- Before production edits, the new colored 384 × 192 fixture produced `NORTH` and `SOUTH`
  with boxes `(38,16)–(161,48)` and `(98,109)–(220,141)`. The test checks all four corners
  with the existing 8-pixel tolerance. Both legacy recognizers, Korean text, blank detection
  and a perspective crop rotated back from vertical also passed on JVM.
- `SessionOptions` stay alive through session close. The environment is borrowed. A short
  monitor protects request admission and last-user teardown; the model mutex serializes
  initialization and inference. The synchronous close path never waits on a suspended request.
  Failed initialization is retried. Legacy internal constructors accepting a scope still work.
- Shared candidate geometry was moved into the cleanup change so each binding has a single
  scoped path to release per-contour resources. Android fills maps per row during that change.
  Source matrices owned by the service are released after conversion, before inference.
- Public defaults now resolve from the receiver at call time. The default argument stubs retain
  their signatures, including for callers who explicitly choose a base model. Shared lifetime
  and I/O helpers are opt-in internals recorded in the core ABI dumps.
- The original POM and Gradle module metadata both contained three `macosx-arm64` classifiers.
  The revised core publication has three classifiers per supported desktop target in **both**
  formats. This increases consumer download size. Test-only resolution stays host-specific.
  `integration/jvm-consumer` verified the Mat API, native loading and real inference on macOS
  against an isolated Maven repository with both metadata formats. Publishing the root KMP
  metadata alongside the JVM publication is necessary for Gradle's transitive dependencies.
  CI repeats the consumer build on each desktop OS. Cross-OS execution of a single binary
  publication remains unverified locally.
- The aggregate module now shares request orchestration across both platforms and depends on
  the runtimes for their native dependencies. Dropping the Compose compiler entirely removed
  the published `$stable` field on `PaddleOcrService` in both ABI checks. Retaining the compiler
  and runtime preserves that ABI. Resource generation stays in the bundled model modules.
- `close()` during first load and between crops, cancelled/retried loads, invalid model bytes,
  empty and mismatched dictionaries, borrowed Mats, rotated crops, skipped candidates and
  simultaneous close are covered by regression tests. The runtime tests compare RGB planes on
  a strided ROI, buffer limits, BGR plane values, normalized padding and ORT buffer ownership.

## JVM measurements

Local macOS arm64, Java 25.0.4.1, bundled v6 engines, cached sessions, one caller. Each run
used a fresh test worker with five warm-ups and 30 timed samples per workload. The cold
request used the two-line fixture. The 960 square contains the same two lines on a white page.

| Workload | Before p50 / p95 (ms) | After buffer reuse p50 / p95 (ms) |
| --- | ---: | ---: |
| 301 × 52 recognition | 15.51 / 19.46 | 12.03 / 12.93 |
| 384 × 192 two-line pipeline | 133.92 / 205.19 | 47.88 / 49.51 |
| 960 × 960 detection | 1,220.52 / 1,587.64 | 149.44 / 151.96 |

Cold observations were 2.061 s and 1.845 s. The sample size for cold starts is too small
to infer a trend. The improvements above reflect the combined changes to each workload.

**Plan adjustment:** initial direct allocation on each detection reached 199,102,464 bytes
of JVM direct buffers at sample 25 of a 100-sample run. It subsequently fell with GC. This
justified one reusable buffer per detector, guarded by its existing inference mutex. Its
limit is reset even when the next image is smaller; close drops the reference. It holds up
to 10.55 MiB at default resolution. There is no global pool.

In the repeat 100-sample run, detection p50/p95 was 161.44/167.57 ms. Direct buffer usage
stayed at 11,980,800 bytes at samples 25/50/75/100. Corresponding process RSS was
592,656 / 590,112 / 589,360 / 589,632 KiB. This supports steady-state reuse on this workload.
It does **not** establish lower total memory: the 30-sample runs reported 341,072 KiB before
and 673,504 KiB after at close. RSS includes model arenas, committed JVM memory and allocator
caches; immediate post-close memory is not a count of live sessions. No forced GC was used.
Physical-device memory, peak native allocations and long-running consumer workloads still need
target-specific profiling.

Additional 30-sample checks on the same machine (ms, p50 / p95):

| Mode | Recognition | Two-line pipeline | 960 × 960 detection |
| --- | ---: | ---: | ---: |
| 2 callers | 25.12 / 27.22 | 83.48 / 87.80 | 312.02 / 344.89 |
| 4 callers | 54.00 / 86.49 | 180.14 / 398.80 | 729.82 / 912.61 |
| 1 caller, load each time | 136.99 / 146.69 | 215.43 / 235.06 | 215.55 / 229.70 |

Concurrent samples measure the time until **all** callers in a group finish. The optional
`OCR_LARGE=true` workloads used a synthetic page tiled with colored text. Cached detection took
91.47 / 113.69 ms at 1920 × 1080 and 172.64 / 177.30 ms at 4032 × 3024. The dense 1080p pipeline
took 489.47 / 539.23 ms. These pages test large raster allocation and crop count; they do not
measure photographic OCR accuracy.

### Back-to-back verification

Ran a second comparison with **100 samples per workload**, first in an isolated export of
`3fb05f5` (the benchmark with the original production code), then with the revised pipeline.
This comparison includes the final orchestration and geometry changes.

| Workload | Original p50 / p95 (ms) | Revised p50 / p95 (ms) |
| --- | ---: | ---: |
| Recognition | 12.17 / 14.20 | 12.76 / 13.88 |
| Two-line pipeline | 122.28 / 138.33 | 50.54 / 52.27 |
| 960 × 960 detection | 1,075.51 / 1,094.30 | 160.40 / 168.10 |

Detection and pipeline medians improved by factors of 6.7 and 2.4. Recognition alone showed
mixed results. Final process RSS was higher in the revised worker (583,040 vs 414,992 KiB);
the revised worker's last three detection samples were 588,768 / 589,392 / 582,672 KiB.
Disabling ORT's CPU arena experimentally yielded inconsistent post-close RSS (474,592 and
635,904 KiB on two runs), so that setting was **reverted**. These initial samples could not
isolate allocator retention from live native objects. See the follow-up below.

With `OCR_RELOAD=true` and 100 samples per workload, recognition, pipeline and detection
medians were 123.48, 189.97 and 196.23 ms. The JVM increased committed heap from 131 to
399 MiB during the run. Direct buffers peaked at 88,510,464 bytes in the sampled detection
intervals and fell to 11,096,064 bytes by the last sample. Reusing a service with cached
models is preferable for sustained traffic with a fixed set of models.

## Native memory follow-up

[Matched profiles and allocation trace excerpts](../docs/jvm-native-memory.md) compare the
original, optimized and fixed workers. The higher RSS coincided with fewer compressed pages
and empty malloc regions. Live allocations and peak physical footprint did not show the
same increase. `9e14a8e` corrected a separate 10.55 MiB JVM input lifetime issue: the
detector now owns and explicitly releases its native storage on replacement and close.
The fixed worker had 40.91 MiB live malloc memory after close versus 50.66 MiB originally
and 52.99 MiB before the fix. The original RSS value is not a guaranteed post-close ceiling.

## Final validation and limits

| Check | Result |
| --- | --- |
| JVM: aggregate, standalone detection/recognition and both runtime suites | 47 tests, zero failures/errors/skips (includes the opt-in benchmark) |
| Android host | 6 tests, zero failures/errors/skips |
| Disposable Android 15 / API 35 arm64 AOSP emulator | 37 tests across the three services, zero failures/errors/skips |
| `spotlessCheck`, Android compilation and all four `checkKotlinAbi` tasks | Passed |
| Standalone published consumer | Two tests passed in each of Gradle metadata and POM-only modes. Verified presence of 15 native binaries and actual two-line inference on macOS arm64. |

The two new core helpers (`OcrLifetime` and `readOcrInput`) require the existing internal
opt-in. The aggregate, detection and recognition ABI snapshots are unchanged.
Native initialization errors, cancellation, reentrant shutdown and postprocessing exceptions
were exercised. The macOS traces cover the benchmark workloads, not every exceptional path;
there is no per-handle leak counter. No existing user device,
remote publication, or Git push was used. The local benchmark is a reproducible diagnostic,
not a portable speed or footprint guarantee.
