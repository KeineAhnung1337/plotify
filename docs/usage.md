# Using Plotify in Eclipse RCP

[Installation and Maven coordinates](../README.md#use-it-in-an-rcp-product) · [JFreeChart migration](jfreechart-migration.md) · [Java examples](migration-examples.md) · [Benchmarks](performance.md)

The exported packages are `dev.plotify` for the data model and `dev.plotify.swt` for the controls. Both controls accept a normal SWT parent. Create them in `ViewPart.createPartControl` or the e4 part’s `@PostConstruct` method. Use the workbench display and event loop. Give the plot a `FillLayout` parent or fill-and-grab layout data under `GridLayout`.

| Need | Choose |
| --- | --- |
| Independent line plots, a shared time window, current readings and one playback clock | `TimeSeriesGrid` |
| One large time trace with background preparation and optional OpenGL | `TimeSeriesGrid` with a single view |
| Several series on a shared Y axis, cursor inspection, chart types, legend or PNG | `ChartCanvas` |
| Data selection and analysis without a display | `Chart.filter`, `ChartFilter.apply`, `SeriesView` |

## Replacement and event order

Register listeners **before** issuing requests. Call widget methods on the SWT thread. Check `event.data instanceof RuntimeException` before using a completion. Separate initial loading, filtering and playback in the part's state so a later filter completion cannot accidentally start a new replay.

| Call | When data changes | What to restore or handle |
| --- | --- | --- |
| `canvas.setChart(chart)` | Immediate, no `SWT.Modify` | Cancels outstanding filtering and clears filter, playback window and zoom. Reapply the filter, then restore a valid X interval on success. |
| `canvas.setFilter(filter)` | `SWT.Modify` can run inside the call for name/X filters. Y bounds and predicates run asynchronously. | Success resets zoom. Failure restores the previous filter and result. Use `getFilteredSeries()` for accepted data. |
| `grid.setSeries(views)` | Immediate, no `SWT.Modify` | Cancels pending loads and live following. Clears focus, history and Y overrides. Retains the X window and any replay clock. Pause before switching to static, then fit if desired. |
| `grid.loadSeries(loader)` or `grid.setFilter(chart, filter)` | One `SWT.Modify` for the latest completed request | Success calls `setSeries`. Failure keeps the existing data. Call `fitToData()` after successful loading if full extent is required. |
| `grid.follow(input, ms, hz, filter)` | Installs channel placeholders, then sends accepted ranges in `SWT.Selection` | Replaces the previous feed or replay. To change the live filter, call `follow` again. Restore focus by channel name if needed. |
| `grid.playAtRate(fn, hz)` | Accepted frames send `SWT.Selection` | Set a matching fixed-duration window before starting. Inspection sends `detail == SWT.DRAG`. Pause the application clock on inspection or error. |
| `grid.pause()` | Holds the current grid | Detaches live following or the replay callback. The receiver, external clock and pending `loadSeries` request have independent lifetimes. |

For application-owned jobs, capture the display on the UI thread, assign each request a generation number, then publish the result with `display.asyncExec`. Inside the runnable, check the control is still alive and the generation is current before applying the result. Invalidate the generation and cancel the job when the input changes or the part closes. Never wait for a worker on the SWT thread.

## Data ownership and live inputs

Build each series once and reuse it across filters, views and replay. Series names identify channels, so give them unique, stable, nonblank names. All X values must be finite and nondecreasing. Duplicates are retained. Infinite Y values are invalid. Use `Double.NaN` for missing readings. A time jump alone does not break a line.

| Factory | Use |
| --- | --- |
| `XYSeries.regular(name, start, step, values)` | Uniform samples, positive step. Copies the Y array and computes X by index. |
| `XYSeries.of(name, times, values)` | Irregular samples. Copies both arrays. Pass equal lengths. |
| `XYSeries.generate(name, start, step, count, reader)` | Large uniform recordings. Calls the reader in ascending index order, writing into the final Y array. |

For a seven-million-point file, implement `readValue(int)` against your recording and call the following on the display thread. The loader, reader and index builder then run on the grid worker. The example uses a one-millisecond period. Use 10 for 100 Hz.

```java
TimeSeriesGrid grid = new TimeSeriesGrid(parent, SWT.NONE);
grid.addListener(SWT.Modify, event -> {
    if (event.data instanceof RuntimeException error) {
        System.getLogger("recordings").log(System.Logger.Level.ERROR, "Load failed", error);
        return;
    }
    grid.fitToData();
});
grid.loadSeries(() -> List.of(
        XYSeries.generate("Sensor 01", 0, 1, 7_000_000, this::readValue).view()));
```

See the [runnable large recording](../src/demo/java/dev/plotify/demo/LargeSeriesDemo.java). The grid starts at 0–10,000 ms. Fit after loading or set the required window explicitly. The listener above fits after **every** successful load or filter. For a dashboard that retains its window, fit only on initial load.

## Live acquisition

Use [TelemetryChart](../examples/rcp/src/example/TelemetryChart.java) for a minimal RCP adapter or [DataModesDemo](../src/demo/java/dev/plotify/demo/DataModesDemo.java) for an interactive example. The example creates simulated readings continuously. The application owns the real device connection.

```java
// Construct once. Use a fixed order for all frames.
LiveBuffer input = new LiveBuffer(channelNames, firstTimestampMillis, 10, 6001);

// On the SWT thread
TimeSeriesGrid grid = new TimeSeriesGrid(parent, SWT.NONE);
grid.setTimeZoomOnly(true);
grid.setReverseDragResetsZoom(true);
grid.follow(input, 5000, 30);

// On the receiver thread, once per synchronized frame
input.append(values);
```

- The constructor takes channel names, first timestamp in milliseconds, period in milliseconds and capacity in frames. With 40 channels and a 10 ms period, 6,001 frames cover 60 seconds including both endpoints. Oldest frames are overwritten. `size()` is retained length and `frameCount()` counts every accepted frame since creation.
- Each `append` copies one value per channel under a lock. Reuse the array after return. Wrong lengths and infinite readings are rejected before modifying the ring. Assemble independent messages by channel ID and time slot in the receiver. Fill missing values or whole missing frames with `Double.NaN`. The time base advances exactly one period per call. For irregular or out-of-order timestamps, normalize upstream or use ordered `XYSeries.of` snapshots to preserve actual timestamps.
- `follow(input, durationMillis, framesPerSecond, filter)` also accepts an immutable `ChartFilter`. The worker copies up to the visible window, indexes and filters it off the display thread, then computes traces. The callback sees snapshot-relative row numbers. Use the timestamp as a stable external key across snapshots. Only a new frame count triggers work in a running follow session. Displaying a short window keeps snapshot allocations smaller.
- `isFollowing()` identifies an active live feed. `isPlaying()` is true during both live following and replay. Stop either with `pause()`. Zoom or pan holds the current snapshot and leaves the receiver running. The overview becomes available on hold. It reflects the held data. The live Y limits expand for newly observed extrema. A time-only zoom preserves the current Y scales.
- To freeze a recording, call `input.snapshot()` in a background job. `snapshot(maxFrames)` takes just the latest requested frames. The returned `LiveBuffer.Snapshot` contains an immutable chart, frame count, time origin and interval. A nonempty snapshot supplies a fresh looping `replayClock()`. It remains independent of subsequent overwrites. Send the snapshot to the SWT thread after checking that the part is still open.
- Switch to a static view with `grid.pause()`, `grid.setTimeZoomOnly(false)`, `grid.setSeries(snapshot.chart().filter(ChartFilter.all()))` and `grid.fitToData()`. For replay of that snapshot, create its clock and use the fixed-span playback calls below. Return to live with `grid.setTimeZoomOnly(true)` and `grid.follow(...)`. A new follow session resets focus, history and scale overrides.
- Stop the application receiver when the part closes. The grid stops its own worker when disposed. Persist long recordings outside the ring. Device transport and disk storage belong to the application.

## Grid playback and navigation

The [complete e4 part](../examples/rcp/src/example/ReplayPart.java) loads all 40 channels in one call. To reproduce the 4× workload after a successful load of 30,000 frames per channel, use the following with a grid whose timestamps start at zero.

```java
ReplayClock clock = new ReplayClock(0, 30_000, 10);
int duration = 60_000;
long now = System.nanoTime();
clock.seek(6_000, now);
clock.speed(4, now);
clock.play(true, now);
grid.setPlaybackWindow(clock.windowAt(now, duration));
grid.playAtRate(t -> clock.windowAt(t, duration), 30);
```

The clock takes a first timestamp in milliseconds, a frame count and a period in milliseconds. Control calls take monotonic nanoseconds. `frameAt(now)` returns a zero-based frame number. `windowForFrame(frame, duration)` supports single stepping. Playback wraps at the end and shows an empty left margin before a full window is available.

- `playAtRate(fn, hz)` accepts 1–240 Hz. `play(fn, delayMillis)` accepts a positive millisecond interval. Both accept a worker callback receiving `System.nanoTime()`. Return a positive fixed span matching `setPlaybackWindow`. An application clock can also drive irregularly timed recordings.
- To pause, call `grid.pause()` and `clock.play(false, System.nanoTime())`. To change the duration, pause, install the new window and restart with the new duration. To resume from an inspected point, seek to the frame corresponding to the right edge first.
- Double-click to enlarge one plot. Use **Esc** to return. `focusPlot(i)` takes an index in `getSeries()`, or −1 for the grid. `setColumns(0)` adapts to size. Positive values set a column count.
- Each Y axis initially covers the whole filtered channel and stays stable during playback. A manual Y zoom stays local to the selected plot. X labels show offsets from the right edge, in seconds or milliseconds. `getVisibleRange()` returns the actual X interval in milliseconds. The readout is the last retained value in that interval. A dash means no reading. The endpoint marker appears when a sample lands on the right edge.

### Grid gestures

Both renderers of `TimeSeriesGrid` support the same gestures. `setTimeZoomOnly(true)` limits selection, panning and wheel zoom to time, clears manual Y ranges and ignores programmatic Y zoom. `setReverseDragResetsZoom(true)` makes a left-button drag of at least four pixels towards the left fit the displayed data. A right-button pan or a navigator drag keeps its regular meaning. Both options default to false. The three-mode demo enables reverse reset by default and time-only zoom in Live. The replay demo and the **7M** window use this control. The single-chart `ChartCanvas` has its [own shortcuts](../README.md#single-chart-interactions).

- Turn the wheel to zoom all plots in time around the pointer. Hold **Ctrl** for the Y axis of the plot under the pointer. Hold **Shift** to zoom time and that plot's Y axis together. **+** and **−** zoom time around the center.
- Drag with the left button for a [rectangle selection](rectangle-zoom.png). A movement of less than four pixels along one axis leaves that axis unchanged. **Esc** cancels an active selection. Drag with the right button to pan. A single drag counts as one history entry.
- Press **Alt + Left** or **Alt + Right** to restore the previous or next viewport, including individual Y levels. Middle-click or press **0** to reset all axes. Starting a new inspection after going back discards forward history.
- The **Overview** strip shows the focused channel, or the first selected channel in grid mode. Its horizontal scale spans all selected channels. Drag the highlighted region to move the shared time interval, drag a handle to move one boundary, or click outside to recenter. The handles stay at least 20 logical pixels apart for usability even when the real window is narrower. Read `getVisibleRange()` for exact timestamps.
- Navigation pauses grid playback on inspection. A click without dragging can still be part of a double-click. External clocks should pause on the inspection event. A Y change affects the view only. It leaves filtering and the channel's latest value intact.

```java
grid.setNavigatorVisible(true);
grid.zoomAt(0.5, 0.5);
grid.zoomYAt(0, 0.5, 0.75);
Range y = grid.getVisibleYRange(0);
if (grid.canZoomBack()) grid.zoomBack();
if (grid.canZoomForward()) grid.zoomForward();
grid.fitToData();
```

The two zoom methods take an anchor fraction in [0, 1] and a positive span multiplier. Y fractions start at the lower bound. Indices address the list returned by `getSeries()`. The navigator defaults to enabled and hides automatically below 260 × 210 logical pixels. `isNavigatorVisible()` reports the configured setting. History holds up to 64 prior viewports and shares immutable ranges. Installing new series or filter results clears history and Y overrides. Setting a playback window or starting playback clears history and retains Y overrides.

### Ownership and events

SWT controls, event listeners, painting and OpenGL calls belong to the display thread. Each grid has one worker for loading, filtering, clock calls, sampling and coordinate preparation. A slow loader can delay frame preparation. Keep callbacks free of SWT calls and check interruption in long-running readers. New loads supersede earlier requests. Use `setSeries` for already indexed snapshots. It cancels pending loads and emits no load-completion event. Replacing the series detaches live input and preserves a running replay clock for filtering. Call `pause()` first to change to static data.

| Grid event | Contract |
| --- | --- |
| `SWT.Modify` | `loadSeries` or `setFilter` completed. Null data indicates success. A `RuntimeException` leaves the previous views in place. |
| `SWT.Selection` | Data is an accepted playback `Range`, an inspection `Range` with `detail == SWT.DRAG`, or a clock/preparation exception. Pause the external clock on inspection. |
| `SWT.DefaultSelection` | Read `getFocusedPlot()` after focus changes. |

The grid coalesces frames when SWT is busy. A clock or frame preparation failure ends playback and sends the exception through `SWT.Selection`. Correct the input before restarting. Hiding a grid suspends frame preparation. When a parent hides the grid, the next completed frame detects it. The next visible paint resumes at the current clock or receiver time. Pause the external clock separately to hold the replay position. Event counts cannot be used to count incoming packets. Stop external subscriptions when the part closes. Disposing the parent releases child controls, the grid worker, timers and native resources. Never dispose the workbench display from a part.

## Filtering and exact data

```java
ChartFilter filter = ChartFilter.all()
        .withSeries("Temperature", "Pressure")
        .withXRange(10_000, 70_000)
        .withYRange(-20, 120)
        .where((series, row) -> qualityFlags.isValid(series.name(), row));
grid.setFilter(chart, filter);
```

Here `qualityFlags` is an application-owned, thread-safe lookup. Bounds are inclusive. Repeated `where` calls combine with AND. The other builders replace their respective fields. An empty `withSeries()` selects none. `ChartFilter.all()` clears everything. To show the built-in form, use `new FilterDialog(grid, chart, filter, next -> grid.setFilter(chart, next)).open()`. Keep the last applied filter in your part for the next opening. Reset in the dialog retains an application predicate.

`chart.filter(filter)` runs synchronously. It returns one view per input in the original order, with empty views for hidden channels. `grid.setSeries(views)` keeps every supplied view, including empty ones. `grid.setFilter(chart, filter)` and filtered `follow` omit channels excluded by name. A selected channel with no matching samples can still appear empty.

`SeriesView` indices are relative to that view. `view.sourceIndex(i)` recovers the row in the underlying `XYSeries`. If the application sorted the inputs, keep a separate mapping to external IDs. Use `window(range)`, `size()`, `x(i)`, `y(i)`, `nearest(x)` and `yBounds()` for exact work. Empty views give −1 for nearest and null for bounds. `connected(i,j)` returns true when all intervening source rows were retained. For adjacent view rows it detects breaks from missing or filtered readings.

`sample(range, width)` and `sampleInto(range, width, buffer)` supply drawing indices. Allocate four integer slots per pixel for the reusable buffer. Dense buckets retain first, lowest, highest and last in source order. Use the exact view for statistics, exports and alarm logic.

## Single-chart API

`ChartFactory` creates immutable line, time, scatter, area and numeric bar charts. Use `createTimeSeriesChart(title, x, y, formatter, series...)` with epoch milliseconds and a zoned `DateTimeFormatter`. Use `chart.withXFormatter(fn)` for custom ticks or `chart.withType(type)` to change geometry.

`ChartCanvas.setChart(chart)` replaces the data and resets filters and zoom. `setChartType` retains the selection. `setVisibleRange(range)` clips to the current bounds and requires a nonempty overlap. `resetZoom()` restores the bounds. `setPlaybackWindow(range)` sets the zoom limits, including blank margins. Pass null to fit filtered data.

Register `SWT.Modify` before `setFilter`. A name or X-only filter can complete immediately. Y ranges and predicates run on a background worker. `getFilter()` returns the request while pending. Check `isFiltering()`, `getFilterError()` and `getFilteredSeries()`. The previous result survives a failed request. The event carries the exception on failure. `openFilters()` opens the built-in dialog. After layout, `savePng(path)` exports the current selection and zoom without the interactive controls. PNG export is synchronous and specific to `ChartCanvas`.

## Appearance

```java
ChartStyle style = ChartStyle.dark()
        .withBackground(0x101824)
        .withPalette(0x80C6FF, 0x7FE2B8, 0xFFC26A)
        .withSeriesColor("Pressure", 0xFFA260)
        .withLineWidth(1)
        .withGridLines(true)
        .withChrome(false, true, false);
grid.setChartStyle(style);
```

Both controls accept immutable styles. Start from `system()`, `light()` or `dark()`. Use 24-bit RGB. Named overrides keep channel colors stable across filters. A width of 0 chooses automatically, explicit widths are 1–16. `withChrome(toolbar, legend, footer)` applies to the single chart. Replay buttons and selectors are part of the demo and can be replaced with workbench commands. Caller-created fonts passed to `setFont` remain caller-owned. Never dispose the color returned by `ChartCanvas.getSeriesColor`.

## Optional OpenGL

SWT is the default renderer. To enable the grid's optional OpenGL renderer, include the JNA bundle in the target platform **and** the product. If needed, add the following dependency alongside Plotify in the consuming POM. Plotify declares JNA optional.

```xml
<dependency>
  <groupId>net.java.dev.jna</groupId>
  <artifactId>jna</artifactId>
  <version>5.16.0</version>
</dependency>
```

The bundle imports `com.sun.jna` in the range `[5.12,6)`. Resolve Plotify with the provider present. Request acceleration with `grid.setOpenGlEnabled(true)` on the display thread or set `-Dplotify.opengl=true` before construction. The method returns the active state. Read `getRenderer()` and `getOpenGlFailure()` for diagnostics, including fallback after a draw. Pass false to switch back.

The backend uses SWT GLCanvas and desktop compatibility OpenGL. It targets GTK/X11 and 64-bit Windows. Only Linux GTK was exercised here. For a Wayland session, launch the **whole process** with `GDK_BACKEND=x11` when XWayland is available. The grid falls back to SWT on unsupported platforms, missing dependencies, recognized software renderers or initialization errors. The test override `-Dplotify.allowSoftwareGL=true` can be very slow. Measure on your target display before choosing a default. See the [performance guide](performance.md).
