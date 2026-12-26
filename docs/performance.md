# Performance on constrained desktops

## Release check for 1.0.1

These Java 17 runs used Linux GTK x86-64, a private Xvnc display, the SWT renderer and one pinned logical CPU of a Ryzen 7 9800X3D. A fast desktop core still has its full clock speed and cache. Use these numbers as a local regression reference.

| Workload | Shell and JVM heap limit | Result |
| --- | --- | --- |
| 40 independent plots at 100 Hz each, 4× replay, 60 s window, 30 Hz requested | 1380 × 800, `-Xmx48m` | 150 paints in 5.001 s, 20.000 s of replay, UI paint median 3.481 ms and p95 5.183 ms |
| One 7,000,000-point series, 120 wheel steps after warm-up | 1280 × 640, `-Xmx128m` | Wheel to next paint median 13.428 ms and p95 16.685 ms |

The [replay](#reproduce-the-replay-comparison) and [zoom](#measure-interactive-wheel-response) protocols below describe what each measurement includes. Live acquisition, physical screen presentation and a full RCP workbench are outside these measurements.

## What the library does

- A regular series stores one primitive double per Y reading. An irregular series adds a double per X reading. Series creation validates and copies input arrays once. The indexed reader in `XYSeries.generate` writes into the final Y array directly. Build large snapshots outside the display thread and reuse them across views.
- A tree stores min and max indices over blocks of 64 values. The index takes roughly 0.25 bytes per reading, excluding array and object headers. A contiguous regular X window locates both bounds arithmetically, checking the neighboring timestamps for rounding and duplicates. Other cases use binary searches. All windows share the original index. Building the index is linear in the row count.
- A Y condition or a predicate examines the rows inside the X bounds. A contiguous result reuses the index. Scattered matches use 16 KiB pages of original row numbers, approximately four bytes per match, with a new extrema index. Missing Y values also require an original-row map. While a new selection runs, the last result remains available.
- Each chart has at most one filter worker. Superseded jobs are interrupted and stale results discarded. A custom predicate should return promptly because it cannot be forcibly stopped. An idle worker expires after 15 seconds.
- Rendering selects up to four readings per horizontal bucket, preserving first, low, high and last in source order. The draw cost depends primarily on plot width and visible series count. A one-sample spike survives. Dense scatter and bar views are representative and can omit intermediate points. Zoom in for detail or use the exact filtered views for calculations.
- Hover reads the exact indexed series with binary search and reuses the cached chart image. Native image memory is separate from the Java heap. A 1024 × 540 image at four bytes per pixel uses about 2.1 MiB before display scaling and extra buffers.

## Seven million readings and zoom

Use the **7M** button in the replay demo. The [large recording](../src/demo/java/dev/plotify/demo/LargeSeriesDemo.java) generates a deterministic waveform with isolated spikes, one sample per millisecond. It loads and indexes on the grid worker. The title reports the exact number of visible readings. Wheel zoom keeps the pointer anchored unless clamping to the data limits. Left-drag to zoom into a rectangle, right-drag to pan and press **0** to fit.

[Full extent](seven-million.png) · [After 20 zoom steps](seven-million-zoom.png)

With no gaps, a uniform series of 7,000,000 readings needs about 55.1 MiB for values and extrema indices. Irregular timestamps add another 53.4 MiB. An input array copied by `regular` remains in memory until its caller releases it. Sparse selections, SWT images, OpenGL buffers, JVM overhead and the workbench need extra space. The demo uses one such channel. Forty channels of this length would require about 2.15 GiB just for regular values and indices. For tight memory limits, load only the active recording or a bounded slice of the archive.

After indexing, a viewport change reuses the data. A 1280-column sample has at most 5,120 representatives. The grid uses one additional bucket for alignment. It reuses index and coordinate scratch buffers, discards superseded frames, and refreshes the time labels after 75 ms of wheel inactivity. Intermediate traces continue to update during the gesture. The grid worker prepares one reduced overview per channel selection and layout size. The cached axes include this preview. Moving the viewport draws only the overlay on top of it. History stores ranges without copying readings.

### Reproduce the zoom sweep

```sh
mvn -Pbenchmark -Dplotify.benchmark=dev.plotify.swt.ZoomBenchmark -Dplotify.heap=128m test-compile exec:exec
```

The [zoom benchmark](../src/test/java/dev/plotify/swt/ZoomBenchmark.java) uses one logical CPU and 128 MiB maximum heap. The reference run used Java 17 on Linux GTK x86-64, pinned to one logical CPU of an AMD Ryzen 7 9800X3D. Initial synthetic generation, validation and indexing together took **362.9 ms**. The sweep changes the window width by a factor of 0.72 around 43% of the width, then reverses direction. Each measurement has 80 warm-up and 240 timed iterations.

| Operation | Median | p95 |
| --- | ---: | ---: |
| Sample all 7M into 1280 columns | 0.160 ms | 1.072 ms |
| Sample changing windows | 0.076 ms | 1.948 ms |
| Draw full range to SWT image | 1.335 ms | 2.990 ms |
| Draw changing zoom to SWT image | 1.152 ms | 3.011 ms |

The draw timings include the single-chart painter, ticks, sampling and native drawing to a 1280 × 640 image. They exclude input dispatch, the grid worker queue, GPU presentation and monitor refresh. The [interactive regression test](../src/test/java/dev/plotify/demo/LargeSeriesDemoTest.java) separately checks the actual SWT grid, anchor preservation through 20 zooms, index reuse and restoration to full extent. To measure only the data path, add `-Dplotify.headless=true`.

### Measure interactive wheel response

```sh
mvn -Pbenchmark -Dplotify.benchmark=dev.plotify.demo.GridZoomBenchmark -Dplotify.heap=128m test-compile exec:exec
```

The [grid benchmark](../src/test/java/dev/plotify/demo/GridZoomBenchmark.java) sends 30 wheel events inward and 30 outward. Each event waits for the next paint before issuing another. After one warm-up cycle it records 120 steps. On the pinned CPU, a 1280 × 640 SWT grid on a private Xvnc display took **13.53 ms median** and **16.47 ms p95** with the navigator enabled from the synthetic wheel event to the next paint callback after application drawing. This includes event processing, worker handoff and display scheduling. It excludes physical mouse input and monitor presentation. The result is a local reference for continuous zoom. The delayed label refresh after the final step falls outside the timed interval.

## Forty plots at 4× replay

At 100 Hz each, forty channels generate 4,000 readings per recorded second. At 4× the clock traverses 16,000 readings per wall-clock second. The inclusive 60-second window can contain 240,040 readings across the grid. The demo indexes a five-minute recording once. These numbers describe replay and omit device ingestion.

- The grid uses one canvas, independent Y scales and a cached axes image. The worker samples all plots at one timestamp. Only the newest pending result is retained. A slower display can skip intermediate frames while recorded time advances.
- Stable time buckets keep historical extrema in the same groups as the window moves. This reduces apparent flicker caused by repeatedly choosing different peaks. SWT draws integer coordinates. The optional OpenGL path uses 1/16-pixel positions, smoothed traces, a cached axes texture and reusable digit glyphs. CPU work still includes the clock, search, extrema, coordinate preparation and layout.
- Start at 30 Hz on constrained devices. A 30 Hz interval is 33.3 ms and a 60 Hz interval is 16.7 ms. Allow time for other workbench events, the compositor and rendering. Lower the requested rate before reducing input fidelity. Keep expensive calculations out of listeners and avoid one UI callback per sample.

### Reproduce the replay comparison

Run each command with the window visible. These settings request SWT, then OpenGL on Linux X11. On Windows omit the environment assignment. See [renderer setup](usage.md#optional-opengl).

```sh
mvn -Pbenchmark -Dplotify.benchmark=dev.plotify.demo.ReplayBenchmark -Dplotify.fastReplay=true test-compile exec:exec
GDK_BACKEND=x11 mvn -Pbenchmark -Dplotify.benchmark=dev.plotify.demo.ReplayBenchmark -Dplotify.fastReplay=true -Dplotify.opengl=true test-compile exec:exec
```

The [replay benchmark](../src/test/java/dev/plotify/demo/ReplayBenchmark.java) logs the active renderer, warms for one second, then counts paint events for five seconds. The following run used the same pinned CPU, a 48 MiB maximum heap, a 1380 × 800 shell and a Radeon RX 7900 XT for the hardware path.

| Renderer | Requested Hz | Paints/s | Replay advance | UI paint median | UI paint p95 |
| --- | ---: | ---: | ---: | ---: | ---: |
| SWT | 30 | 30.0 | 20.00 s | 4.146 ms | 6.408 ms |
| OpenGL | 60 | 39.4 | 19.96 s | 0.321 ms | 0.977 ms |

UI paint time starts at the SWT paint event and ends after the application draws, including the swap call for OpenGL. It excludes worker computation and does not measure GPU completion or end-to-end latency. The OpenGL run reduced UI work and fell short of 60 paints per second. Inspect real displays for frame pacing, tearing, tick readability and input lag. Software OpenGL or remote desktop drivers may perform worse than SWT.

## Three-million-reading filter and chart comparison

Run the following at the project root on JDK 17 with a graphical session.

```sh
mvn -Pbenchmark test-compile exec:exec
mvn -Pbenchmark -Dplotify.noise=true test-compile exec:exec
```

The [benchmark](../src/test/java/dev/plotify/swt/Benchmark.java) forks a JVM with `-Xmx48m` and `-XX:ActiveProcessorCount=1`. Set `-Dplotify.points=250000` to change the number of points **per series**, `-Dplotify.heap=96m` to increase the heap, or `-Dplotify.headless=true` to skip native drawing. On Linux, prefix the Maven command with `taskset -c 2` to pin it to CPU 2 if that processor is available. The processor-count JVM option by itself does not pin threads.

### Reference run

Three regular series of 1,000,000 readings each, 1024 × 540 offscreen SWT image, Linux GTK x86-64, Java 17, one pinned logical CPU of an AMD Ryzen 7 9800X3D, 48 MiB maximum heap setting. The smooth workload includes isolated spikes. The noisy workload uses seeded uniform random values. Each measurement follows ten warm-up iterations. Redraw timings include sampling, labels and native drawing to the image. They exclude display presentation, initial data generation, input indexing and application event queues.

| Operation | Smooth median | Smooth p95 | Noisy median | Noisy p95 |
| --- | ---: | ---: | ---: | ---: |
| X filter | 0.004 ms | 0.008 ms | 0.006 ms | 0.028 ms |
| Y filter and index | 8.31 ms | 8.39 ms | 19.33 ms | 20.73 ms |
| Sample 1024 columns | 0.32 ms | 2.76 ms | 0.62 ms | 2.26 ms |
| Line redraw | 3.26 ms | 5.08 ms | 6.44 ms | 9.25 ms |
| Line redraw after Y filter | 2.92 ms | 3.87 ms | 4.03 ms | 6.47 ms |
| Area redraw | 1.86 ms | 3.99 ms | 10.86 ms | 12.56 ms |
| Scatter redraw | 1.94 ms | 4.02 ms | 2.82 ms | 4.63 ms |
| Bar redraw | 2.30 ms | 4.71 ms | 8.69 ms | 9.40 ms |

These numbers describe a local smoke benchmark. Pinning a fast processor limits concurrency while retaining its clock speed and cache. Check the target PCs with their actual data, screen scaling and RCP workload before setting a frame-rate or latency budget.
