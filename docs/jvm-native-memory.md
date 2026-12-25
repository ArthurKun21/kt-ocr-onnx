# JVM OCR memory profile — 2026-12-25

The original Gradle runs reported **414,992 → 583,040 KiB RSS immediately after close**.
Those workers had exited before there was an allocation trace. The following reproductions
separate live allocations, free pages still held by the allocator, and macOS memory compression.

## Matched comparison

The three revisions were `3fb05f5` (original production code plus characterization tests),
`35778c8` (optimized pipeline), and `9e14a8e` (explicit JVM storage owner). Each used the same
macOS arm64 host, JBR 25.0.4.1, `-Xmx512m`, native access enabled, one caller, cached v6
models, and the corresponding `jvmTest` runtime classpath. Each fresh JVM called
`OcrBenchmark.measurePipeline()` once: cold two-line OCR, then five warmups and 100 samples
each of 301 × 52 recognition, 384 × 192 two-line OCR and 960 × 960 detection, in that order.
The worker sampled immediately after the last inference and immediately after `use` returned.
No forced collection, allocator pressure relief or stack logging was used in this comparison.

| MiB unless noted | Original | Optimized | Explicit owner |
| --- | ---: | ---: | ---: |
| Live malloc bytes before close | 370.45 | 372.98 | 371.22 |
| Live malloc bytes after close | 50.66 | 52.99 | **40.91** |
| Physical footprint after close | 569.10 | 561.86 | **560.64** |
| Peak physical footprint | 569.55 | 562.35 | **561.13** |
| Resident size after close | 396.50 | 501.47 | 500.88 |
| Internal resident memory after close | 341.95 | 446.30 | 445.72 |
| Compressed memory after close | 226.20 | 114.66 | 114.05 |
| JVM heap committed after close | 131 | 131 | 131 |
| JVM collections (count) | 1,172 | 20 | 20 |
| Process elapsed (seconds) | 140.0 | 27.7 | 28.9 |

The optimized run reproduced an RSS increase of 104.97 MiB. Internal resident pages increased
by 104.35 MiB while compressed pages decreased by 111.54 MiB. The worker had a slightly
smaller peak footprint. The comparison includes very different process lifetimes and collection
counts. It explains the reproduced RSS gap without establishing an exact allocation breakdown
for the earlier, untraced runs.

The in-process samples used `task_info(mach_task_self(), TASK_VM_INFO, ...)` fields
`resident_size`, `internal`, `compressed`, `phys_footprint` and `ledger_phys_footprint_peak`,
and `malloc_zone_statistics(NULL, &stats).size_in_use` for all malloc zones. Values are
bytes divided by 1,048,576. Raw post-close counters from the same samples:

```text
revision   resident    internal    compressed   footprint   peak        malloc-live
3fb05f5    415760384   358563840   237191168    596739680   597214816   53118128
35778c8    525828096   467976192   120225792    589153864   589661768   55563968
9e14a8e    525205504   467369984   119586816    587875864   588383768   42894848
```

## Allocation trace and fix

Separate diagnostic passes enabled `MallocStackLogging=1` on the worker and
`-XX:NativeMemoryTracking=summary`. At each checkpoint the observer kept the worker alive
and collected the following reports, substituting the test worker PID:

```sh
vmmap -summary "$pid"
heap -s -z --noContent "$pid"
malloc_history "$pid" -callTree -ignoreThreads -noContent
"$JAVA_HOME/bin/jcmd" "$pid" VM.native_memory summary scale=KB
```

For a repeat investigation, set `OCR_BENCHMARK=100`, run the aggregate `jvmTest` benchmark
on its own, and suspend the worker at the end of the `detect960` measurement and after
`service.close()` in `OcrBenchmark.kt`. Capture RSS and process counters before attaching
tools. The tools can cause additional page compression. HotSpot NMT covers JVM allocations;
use `heap` and `malloc_history` for C++ allocations in OpenCV and ONNX Runtime. Keep raw
reports local; they include paths, addresses and binary lists.

- **Sessions.** In the original and optimized attribution passes (eight measured iterations
  after five warmups), and the explicit-owner pass (100), `heap` attributed 310,889,792 bytes
  across 146 live allocations to `BFCArena` before close and zero afterward. `BFCArena::Extend`
  alone accounted for 291,160,064 bytes in 12 allocations. The full 100-sample post-close
  traces also contained no live `BFCArena::Extend` allocations in any revision.
- **Allocator.** On the fixed worker, `vmmap` showed 301.4 MiB of `Malloc Large` before close.
  After close that category was gone; `Malloc Large (empty)` had grown from 11.8 to 313.3 MiB,
  including 167.4 MiB resident and 131.9 MiB swapped/compressed. This explains why closing
  hundreds of MiB of live allocations can leave RSS virtually unchanged.
- **Input.** Both earlier 100-sample workers retained a 10,816 KiB malloc block at close.
  The direct buffer pool contained 11,059,200 and 11,943,936 bytes respectively. Both dropped
  to zero after a separate diagnostic GC. The detector previously discarded a direct NIO
  reference, leaving reclamation to the JVM. The JVM detector now owns a JavaCPP `FloatPointer`
  behind its NIO view and releases it on growth and shutdown, after the previous tensor closes.
  Android still uses a runtime-managed direct buffer. No production GC, allocator flags or
  process-wide pressure relief are required.

Selected records from the fixed 100-sample allocation trace:

```text
                              active             closed
heap: BFCArena::Extend        12 / 291160064 B    0
heap: FloatPointer_allocateArray 1 / 11075584 B   0
malloc_history: FloatPointer_allocateArray 1 (10.6M)   0
JavaCPP tracked bytes         11059664           464
JVM direct pool bytes         0                  0
GC collection count           20                 20
```

The JavaCPP delta is exactly `960 × 960 × 3 × 4` bytes; `heap` reports allocator-rounded
block sizes. Moving memory between counters alone would be insufficient evidence. Across
the three 100-sample stack-logged runs `heap` reported 56,315 / 56,937 / 47,367 KiB live
after close. In a subsequent diagnostic GC pass, live malloc usage converged to
44.35 / 44.17 / 44.20 MiB. The application does not force collection.

## Repeat checks and decision

Five consecutive create/run/close cycles in one JVM, each with five warmups and 25 samples per
workload, yielded these live post-close malloc totals in MiB:

```text
35778c8   51.43  51.32  53.20  51.42  54.56
9e14a8e   40.05  40.16  39.66  42.35  43.26
```

The fixed worker returned to 464 JavaCPP bytes on every close. There was no accumulation
of one workspace or session per cycle. Small changes in process-wide malloc totals include
the warming JVM. This bounded check cannot rule out all slower leaks.

In an isolated trial disabling the detector CPU arena reduced live allocations **while open**,
but four repeated cycles peaked at 677,758,632 bytes of physical footprint versus 633,357,968
with the default. The mixed large-page workload also peaked higher. Both released their
sessions. Keep the default allocator.

The final Gradle worker measured detection p50/p95 of 152.47/157.10 ms and pipeline
48.40/50.44 ms over 100 samples. JavaCPP bytes fell from 11,059,664 to 464 on close
with 26 collections at both checkpoints, even as RSS went from 636,336 to 636,864 KiB.
The memory criterion is supported for live allocations and peak physical footprint on this
host. **Immediate RSS remains variable and can exceed the original run.** The result is
specific to this workload and macOS allocator; other operating systems need their own traces.
