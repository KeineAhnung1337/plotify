# Plotify SWT

A Java 17 OSGi bundle for Eclipse RCP. Use `TimeSeriesGrid` for independent message plots with synchronized replay, or `ChartCanvas` for a single interactive XY, time, scatter, area or numeric bar chart. Both controls use SWT. The grid also has an optional OpenGL renderer.

**Replacing JFreeChart with Qwen 4 35B?** Open the application repository, give Qwen access to this checkout or the extracted kit, and paste the [migration prompt](docs/qwen-migration.md). It points to the [per-view checklist](docs/jfreechart-migration.md) and [Java examples](docs/migration-examples.md).

## Use it in an RCP product

**Java 17 · Maven `de.kxine:plotify-swt:1.0.1` · OSGi `dev.plotify.swt`**

1. Install once using the command for your copy of Plotify. Set `JAVA_HOME` to a JDK 17. On Windows, use `.\mvnw.cmd` in place of `./mvnw`.
2. Add the dependency below to the POM that supplies the consuming plug-in’s target platform.
3. Expose Maven bundles to Tycho, update the consuming manifest and include Plotify in the shipped product.

| Starting point | Run from the Plotify root |
| --- | --- |
| Source checkout | `./mvnw clean install` |
| Extracted `plotify-swt-1.0.1-kit.zip` | `./mvnw install:install-file` installs the prebuilt JAR, POM, sources and Javadoc |
| Maven Central or a team repository hosting this version | Use the dependency directly |

Until the version is available in your repository, use the checkout or kit. If you used an earlier local build under `dev.plotify`, change only the Maven group to `de.kxine`. Keep your Java imports and OSGi bundle names. See [the distribution guide](docs/distribution.md) for Eclipse PDE, CI, checksums and [Maven Central releases](docs/distribution.md#maven-central).

```xml
<dependency>
  <groupId>de.kxine</groupId>
  <artifactId>plotify-swt</artifactId>
  <version>1.0.1</version>
</dependency>
```

For Tycho, merge the following into the existing `target-platform-configuration` plug-in. Keep your project's Tycho version and existing SWT target. If you already use `pomDependencies` with `consider` or `wrapAsBundle`, the bundle metadata is already available to Tycho.

```xml
<plugin>
  <groupId>org.eclipse.tycho</groupId>
  <artifactId>target-platform-configuration</artifactId>
  <version>${tycho.version}</version>
  <configuration>
    <pomDependencies>consider</pomDependencies>
  </configuration>
</plugin>
```

Append Plotify to the consuming bundle's existing `META-INF/MANIFEST.MF` requirements.

```text
Require-Bundle: org.eclipse.swt,
 dev.plotify.swt;bundle-version="[1.0.1,2.0.0)"
```

Include `dev.plotify.swt` in your product's feature or plug-in list so the runtime ships the bundle. In Eclipse PDE, add the kit’s `eclipse/` directory to your active target for the binary and matching sources. The product supplies its own SWT host and native fragment. Plotify bundles no SWT, JNA or demo classes.

The [standalone Tycho consumer](examples/rcp/pom.xml) has a minimal target with SWT, Equinox and Jakarta annotations for the e4 example. Your existing RCP target supplies these dependencies. Only the example uses the annotation API. The core library needs SWT. For GPU rendering, include the optional JNA bundle as described in the [renderer setup](docs/usage.md#optional-opengl). From the project root, after installation, run

```sh
./mvnw -f examples/rcp/pom.xml clean verify
```

Add `-Psmoke` on a graphical Linux desktop to exercise both controls in Equinox. The wrapper pins Maven 3.9.9 for Tycho 4.0.13 on Java 17. The example selects Tycho 5.0.3 on JDK 21 or newer. Both builds target Java 17.

![Forty independently scaled message plots in the SWT replay demo](docs/message-replay.png)

## Start here

| Task | Guide or working example |
| --- | --- |
| Replace JFreeChart in another repository | [Migration guide and acceptance checklist](docs/jfreechart-migration.md) |
| Hand a product migration to Qwen 4 35B | [Copyable prompt and resume instructions](docs/qwen-migration.md) |
| Port a chart, live feed or export | [Before and after examples and data checks](docs/migration-examples.md) |
| Change Plotify itself | [Repository guide](AGENTS.md) |
| Switch between live acquisition, static data and replay | [TelemetryChart for RCP](examples/rcp/src/example/TelemetryChart.java) and [input guide](docs/usage.md#live-acquisition) |
| Create an Eclipse e4 view | [Compiled ReplayPart](examples/rcp/src/example/ReplayPart.java) |
| Build a chart in a classic ViewPart | [PowerChart](examples/rcp/src/example/PowerChart.java) |
| Load data, replay, zoom, filter and style plots | [API and threading guide](docs/usage.md) |
| Draw a large recording | [Seven-million-point demo](src/demo/java/dev/plotify/demo/LargeSeriesDemo.java) and [zoom measurements](docs/performance.md#seven-million-readings-and-zoom) |
| Select a renderer and reproduce timing measurements | [Performance guide](docs/performance.md) |

## Try live, replay and static data

```sh
mvn -Dexec.mainClass=dev.plotify.demo.DataModesDemo compile exec:java
```

[DataModesDemo](src/demo/java/dev/plotify/demo/DataModesDemo.java) runs a synthetic receiver independently of the visible mode. Every 10 ms it appends a fresh frame of 40 readings. The UI requests up to 30 refreshes per second. To try the optional Linux OpenGL path, prefix the command with `GDK_BACKEND=x11` and add `-Dplotify.opengl=true`.

1. In **Live**, press **Impuls**. Drag across a plot to [select a time interval](docs/live-time-zoom.png) without changing the Y axes. The view holds while acquisition continues. **Live folgen** follows the latest reading with the selected duration. **Zeitfenster** selects a preset from 5 to 60 seconds.
2. Press **Puffer übernehmen** to capture the newest 60 seconds or all frames available since startup. **Statisch** shows that fixed recording with [rectangle zoom](docs/static-rectangle.png). The receiver keeps writing to a separate ring.
3. Choose **Als Replay** or **Replay** to play the same recording with pause, seeking, 10 ms stepping and speed control. Before capturing, Replay and Statisch use a five-minute example. **Beispieldaten** restores it.
4. With **← Reset** checked, drag from left to right to zoom and from right to left to fit the displayed data. Uncheck it to zoom into the selected area in either direction. Right-button dragging still pans. **7M** opens a separate static stress test with the selected gesture policy.

## Run the replay demo

Use a JDK 17 Maven environment with a graphical desktop. From the repository root run

```sh
./mvnw clean install
./mvnw compile exec:java
```

The first command installs `target/plotify-swt-1.0.1.jar` and its attachments locally. It also creates the [portable ZIP](docs/distribution.md#portable-kit) under `target/`. The demo plays a five-minute synthetic recording. Each of 40 channels has 30,000 values at 10 ms intervals. The replay clock advances independently of screen refresh.

- **Pause**, step by **±10 ms** or seek using the timeline. Change the speed from 0.25× to 4× and the window from 2 to 60 seconds.
- Double-click a plot to expand it. Press **Esc** to return. Zooming and panning pause playback for inspection. Press **0** to fit all data. Play resumes with the duration in the Window selector.
- Use **Filters** to select messages or restrict numeric X and Y bounds. X values in this demo are milliseconds from the start. **All 40** resets all filters.
- Use the appearance selector or **GPU** switch to compare styles and renderers. Hover over the GPU switch for the active renderer or the fallback reason.
- **7M** opens a second window with 7,000,000 readings. Allow at least 128 MiB of Java heap for the demo with that window open.

The large recording loads on a worker. The same [navigation controls](docs/usage.md#grid-gestures) work in both windows. Compare the [full recording](docs/seven-million.png) with [9,812 visible readings after 20 zooms](docs/seven-million-zoom.png). The same indexed series supplies both views.

| Grid gesture | Effect |
| --- | --- |
| Wheel, Ctrl + wheel, Shift + wheel | Zoom time, the current plot’s values, or both axes at the pointer |
| Left drag | Zoom into a rectangle. A horizontal or vertical line selects only one axis. |
| Right drag | Pan within the recording and the current plot's Y bounds |
| Middle click or **0** | Restore the full recording and all Y scales |
| Alt + **←** or **→** | Step backward or forward through zoom and pan history |
| Drag the highlighted range in **Overview** | Move the time window. Drag either handle to resize it. Click outside to recenter. |

These commands start the accelerated stress case on Linux GTK/X11 and the original single-chart demo, respectively.

```sh
GDK_BACKEND=x11 mvn -Dplotify.opengl=true -Dplotify.fastReplay=true compile exec:java
mvn -Dexec.mainClass=dev.plotify.demo.Demo compile exec:java
```

## Replay in a workbench view

The grid owns its worker and the pending frame queue. The following example accepts existing, immutable series. For large inputs, construct the series inside `loadSeries` as shown in [ReplayPart](examples/rcp/src/example/ReplayPart.java). The series in this example start at zero and share a 10 ms sampling interval.

```java
TimeSeriesGrid grid = new TimeSeriesGrid(parent, SWT.NONE);
grid.setSeries(channels.stream().map(XYSeries::view).toList());
ReplayClock clock = new ReplayClock(0, 30_000, 10);
long now = System.nanoTime();
clock.seek(500, now);
clock.play(true, now);
grid.setPlaybackWindow(clock.windowAt(now, 5_000));
grid.playAtRate(t -> clock.windowAt(t, 5_000), 30);
```

The worker prepares plot geometry independently of the display. SWT paints the most recent completed frame. The clock expects recorded data. For incoming device packets, connect the application receiver to `LiveBuffer.append` and use `grid.follow`. See [data ownership and live inputs](docs/usage.md#data-ownership-and-live-inputs).

## Create and filter a chart

![Single chart with a shared Y axis](docs/plotify-swt.png)

In `ViewPart.createPartControl(Composite parent)` or an e4 part, create the control on the display thread. For a parent with `GridLayout`, give it fill and grab layout data.

```java
import dev.plotify.ChartFactory;
import dev.plotify.ChartFilter;
import dev.plotify.XYSeries;
import dev.plotify.swt.ChartCanvas;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

// Inside the part
private ChartCanvas plot;

public void createPartControl(Composite parent) {
    XYSeries a = XYSeries.regular("A", 0, 1, 21, 28, 33, 48, 37, 43);
    XYSeries b = XYSeries.regular("B", 0, 1, 12, 14, 23, 19, 20, 32);
    plot = new ChartCanvas(parent, SWT.NONE,
            ChartFactory.createXYLineChart("Output", "Seconds", "MW", a, b));

    plot.addListener(SWT.Modify, event -> {
        if (event.data instanceof RuntimeException error) {
            // Report the error through your application's logger.
            return;
        }
        var exact = plot.getFilteredSeries();
        // Each SeriesView retains the original row numbers through sourceIndex(i).
    });
    plot.setFilter(ChartFilter.all()
            .withSeries("A", "B")
            .withXRange(1, 5)
            .withYRange(10, 45)
            .where((series, row) -> series.y(row) >= 0));
}

public void setFocus() {
    plot.setFocus();
}
```

- Use `XYSeries.of(name, x, y)` for irregular data and `XYSeries.regular(name, start, step, y)` for equally spaced readings. Inputs are copied. Series names must be unique within a chart. X values must be finite and sorted in ascending order, with duplicates allowed. NaN Y values mark gaps. Infinite Y values are rejected.
- Build large series and their indexes on a background job. Pass the finished chart to `plot.setChart(chart)` on the SWT thread. This replaces the dataset and resets filters and zoom. Series are immutable snapshots. Use `LiveBuffer` and `TimeSeriesGrid.follow` for uniform live inputs.
- `createTimeSeriesChart` expects epoch milliseconds and a `DateTimeFormatter` with a zone. See [Demo.java](src/demo/java/dev/plotify/demo/Demo.java). The numeric filter dialog uses epoch milliseconds for those X bounds.
- Filters combine by intersection and include both endpoints. `where` predicates can use the original row to look up metadata. They must be thread safe and avoid accessing SWT controls. `ChartFilter.all()` clears every condition. The dialog's Reset clears its fields and keeps an application predicate.
- X-only and series-only selections apply immediately. Y ranges and custom predicates run off the display thread. The last successful result remains visible until completion. A newer request cancels stale work. Use `isFiltering()`, `getFilterError()` and `SWT.Modify` for integration. A failed filter preserves the previous result. Disposing the control releases its image, drawing resources and worker.
- For synchronous use without a display, call `chart.filter(filter)`. Each result corresponds to one series in input order. Hidden series have empty views. `view.window(range)` returns a further exact slice. Filtering and missing rows break drawn lines.

## Single-chart interactions

| Action | Control |
| --- | --- |
| Toggle a series | Click its legend entry |
| Edit selections and numeric bounds | Filters or Ctrl+F |
| Change chart type | Type menu or right-click |
| Zoom | Wheel, +, − or drag horizontally |
| Pan | Shift + drag |
| Fit filtered data | Fit, double-click, 0 or Escape |
| Inspect values | Hover for the nearest retained reading in each series |
| Save a PNG of the current view | Export button, Ctrl+S or `plot.savePng(path)` |

## Performance and testing

See [measurements and reproduction commands](docs/performance.md) for the 40-plot workload, a seven-million-point zoom sweep and three-million-point filtering. The demo and native tests were exercised on Linux GTK x86-64. The main library used SWT 3.128.0 and the standalone Equinox consumer also ran with SWT 3.131.0.

```sh
mvn test
mvn -Dplotify.swtTests=true test
mvn -Pbenchmark test-compile exec:exec
mvn -Pbenchmark -Dplotify.noise=true test-compile exec:exec
```

The first test command works without a graphical session. The native test needs a display and writes the widget preview and PNG exports under `target/`. The benchmark can skip SWT with `-Dplotify.headless=true`.

## License

Plotify is available under the [Apache License 2.0](LICENSE). You can use it for free in both open-source and commercial applications. If you redistribute Plotify, include the license and retain the applicable notices.
