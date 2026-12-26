# JFreeChart to Plotify SWT 1.0.1 by example

Use one recipe at a time. Each Java block is a complete class. Add the application's package declaration when copying a helper into a bundle. `VoltagePlot`, `MessagePlots` and `RecordingAdapter` are example names. Only classes under `dev.plotify` and `dev.plotify.swt` ship in Plotify.

| Current task | Read |
| --- | --- |
| Replace an XY dataset, chart and SWT host | [One XY chart](#one-xy-chart) |
| The existing data provider still returns a JFreeChart dataset | [Temporary bridge](#temporary-bridge) |
| Independent channels, a receiver, replay or static inspection | [Live, static and replay](#live-static-and-replay) |
| Check duplicates, gaps, spikes, frame positions and filters | [Data check](#data-check) |

## One XY chart

Suppose an RCP view builds a voltage chart from ordered timestamps in milliseconds and readings in volts. Duplicate times are valid. A missing reading is a gap. The following **old code** illustrates a JFreeChart 1.5.5 factory. Keep the product's actual input and units.

```java
import org.jfree.chart.ChartFactory;
import org.jfree.chart.JFreeChart;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

final class LegacyVoltage {
    static JFreeChart model(double[] millis, double[] volts) {
        XYSeries channel = new XYSeries("Voltage", false, true);
        for (int i = 0; i < millis.length; i++) {
            Number reading = Double.isNaN(volts[i]) ? null : volts[i];
            channel.add(millis[i], reading);
        }
        return ChartFactory.createXYLineChart("Supply", "ms", "V",
                new XYSeriesCollection(channel));
    }
}
```

The **replacement** models the same input directly. Build `VoltagePlot.model` on a job for large arrays. Pass a stable snapshot to the job. Call `create` once from the SWT side of the part. The callbacks let the part update a linked table or report a failure.

```java
import dev.plotify.Chart;
import dev.plotify.ChartFactory;
import dev.plotify.ChartFilter;
import dev.plotify.SeriesView;
import dev.plotify.XYSeries;
import dev.plotify.swt.ChartCanvas;
import dev.plotify.swt.ChartStyle;
import java.util.List;
import java.util.function.Consumer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

final class VoltagePlot {
    static Chart model(double[] millis, double[] volts) {
        XYSeries channel = XYSeries.of("Voltage", millis, volts);
        return ChartFactory.createXYLineChart("Supply", "ms", "V", channel);
    }

    static ChartCanvas create(Composite parent, Chart chart, ChartFilter filter,
            Consumer<List<SeriesView>> accepted, Consumer<RuntimeException> failed) {
        ChartCanvas canvas = new ChartCanvas(parent, SWT.NONE, chart);
        canvas.setChartStyle(ChartStyle.system().withSeriesColor("Voltage", 0x3684ED));
        canvas.addListener(SWT.Modify, event -> {
            if (event.data instanceof RuntimeException error) failed.accept(error);
            else accepted.accept(canvas.getFilteredSeries());
        });
        canvas.setFilter(filter);
        return canvas;
    }
}
```

**Wire the caller.** Replace the old chart field and host with a `ChartCanvas` field. In a classic `ViewPart`, assign it in `createPartControl` and forward `setFocus()`. In e4, use the existing creation and focus hooks. A parent using `GridLayout` needs `canvas.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true))` with `org.eclipse.swt.layout.GridData`. Keep the parent layout when it also owns other controls. Remove the old chart listener and any unused `SWT_AWT` bridge. The workbench owns the display.

**Update and restore.** `canvas.setFilter` can invoke `accepted` before `create` returns. Use the callback's argument, since the containing part's field can still be null. For a replacement dataset, call `canvas.setChart(nextChart)`, then reapply the desired filter. Restore a saved X range only after successful filtering and only if it overlaps the new bounds with positive width. See [event order](usage.md#replacement-and-event-order).

**Adapt other inputs.** `XYSeries.of` requires equal lengths and finite, nondecreasing X. Preserve duplicate semantics. If the old implementation updated an existing timestamp, first apply that same replacement rule in the application. If sorting is permitted, sort times, values and original IDs together. For uniformly spaced readings use `XYSeries.regular("Voltage", firstMillis, 10, volts)`. For several channels, pass `channels.toArray(XYSeries[]::new)` to the factory. For calendar labels use `ChartFactory.createTimeSeriesChart(title, xLabel, yLabel, formatter, series)` with epoch milliseconds and a `java.time.format.DateTimeFormatter` configured with the product's zone.

**Export and selection.** Use `canvas.savePng(path)` on the SWT thread after layout and successful filtering. Check the actual dimensions and visible time window. For a CSV or linked table, use the accepted views. Restrict a view with `view.window(canvas.getVisibleRange())` only if the action operates on visible data. Capture immutable views on SWT, then write large exports in a job. Resolve row IDs on the same view that produced the index. Keep full archival exports based on the source if they include missing or hidden rows.

## Temporary bridge

Use only during a staged migration if the producer still supplies `XYDataset`. Read a thread-safe snapshot according to its owner's rules. This copy assumes ordered X values and preserves duplicates and units. It only carries X and Y. Interval endpoints, metadata and custom dataset semantics need separate handling.

```java
import dev.plotify.XYSeries;
import org.jfree.data.xy.XYDataset;

final class RecordingAdapter {
    static XYSeries copy(XYDataset data, int channel, String stableName) {
        int count = data.getItemCount(channel);
        double[] x = new double[count];
        double[] y = new double[count];
        for (int row = 0; row < count; row++) {
            x[row] = data.getXValue(channel, row);
            Number reading = data.getY(channel, row);
            y[row] = reading == null ? Double.NaN : reading.doubleValue();
        }
        return XYSeries.of(stableName, x, y);
    }
}
```

Compare this copy with the direct model for the same recording. Then move the producer to primitive readings and remove the adapter, legacy dataset and dependency together. Avoid this extra copy for a seven-million-row recording. Use [the indexed reader](usage.md#data-ownership-and-live-inputs) for large uniform inputs.

## Live, static and replay

Use the [compiled RCP receiver](../examples/rcp/src/example/TelemetryChart.java) for basic switching. The following alternative adds filtering, replay seeking and an inspection pause. It assumes a fixed sampling period, a trailing window and looping replay. A product with a shared playback service should retain its own clock and pass its worker-safe window function to `playAtRate`. Preserve the product's end-of-recording policy.

```java
import dev.plotify.ChartFilter;
import dev.plotify.LiveBuffer;
import dev.plotify.ReplayClock;
import dev.plotify.SeriesView;
import dev.plotify.swt.TimeSeriesGrid;
import java.util.List;
import java.util.function.Consumer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

final class MessagePlots {
    // Construct in an application job. The selected views share the snapshot.
    record Recording(LiveBuffer.Snapshot source, List<SeriesView> views) {
        static Recording select(LiveBuffer.Snapshot source, ChartFilter filter) {
            var selected = source.chart().series().stream()
                    .filter(s -> filter.includes(s.name()))
                    .map(filter::apply).toList();
            return new Recording(source, selected);
        }
    }

    final TimeSeriesGrid grid;
    private ReplayClock clock;

    MessagePlots(Composite parent, Consumer<RuntimeException> failed) {
        grid = new TimeSeriesGrid(parent, SWT.NONE);
        grid.setReverseDragResetsZoom(true);
        grid.addListener(SWT.Selection, e -> {
            if (e.detail == SWT.DRAG || e.data instanceof RuntimeException) {
                if (clock != null) clock.play(false, System.nanoTime());
            }
            if (e.data instanceof RuntimeException error) failed.accept(error);
        });
    }

    void pause() {
        grid.pause();
        if (clock != null) clock.play(false, System.nanoTime());
    }

    void live(LiveBuffer input, ChartFilter filter) {
        pause();
        clock = null;
        grid.setTimeZoomOnly(true);
        grid.follow(input, 60_000, 30, filter);
    }

    void showStatic(Recording recording) {
        pause();
        clock = null;
        grid.setTimeZoomOnly(false);
        grid.setSeries(recording.views());
        grid.fitToData();
    }

    void replay(Recording recording, int frame, double speed) {
        showStatic(recording);
        if (recording.source().size() < 2 || recording.views().isEmpty()) return;
        ReplayClock next = recording.source().replayClock();
        int duration = 60_000;
        long now = System.nanoTime();
        next.seek(frame, now);
        next.speed(speed, now);
        next.play(true, now);
        clock = next;
        grid.setPlaybackWindow(next.windowAt(now, duration));
        grid.playAtRate(t -> next.windowAt(t, duration), 30);
    }
}
```

| Where | Application action |
| --- | --- |
| Receiver setup | Create one `LiveBuffer input = new LiveBuffer(channelNames, firstMillis, 10, 6001)` per synchronized stream. Keep channel IDs unique and in a fixed order. |
| Receiver callback | Aggregate the 40 messages for a 10 ms slot, fill missing readings with `Double.NaN`, then call `input.append(values)` once. Submit an all-NaN frame for a missing slot. Never schedule an SWT runnable per reading. |
| SWT part | Construct `MessagePlots` once, apply the existing layout and call `plots.live(input, filter)`. A new live filter uses the same call. Acquisition continues during inspection. |
| Capture job | Call `var snapshot = input.snapshot()`, then `MessagePlots.Recording.select(snapshot, filter)`. Keep the same snapshot for subsequent filters. Publish only the latest result if the part is still open. Invalidate pending captures on any mode change. |
| Static and replay actions on SWT | Use `plots.showStatic(recording)` for rectangle zoom or `plots.replay(recording, 0, 4.0)` for 4× from the beginning. A short recording initially has a blank left margin. `plots.pause()` stops grid and clock. |
| Resume from inspection | Compute the zero-based frame by rounding `(plots.grid.getVisibleRange().max() - snapshot.firstMillis()) / snapshot.periodMillis()`. Seek against the underlying recording even when the filter removed rows. This example restarts the fixed window and resets focus and Y zoom. Restore those separately if required. |
| Part disposal | Unsubscribe the receiver, invalidate pending application jobs and remove external listeners. Parent disposal releases the grid. Avoid any new workbench display or nested event loop. |

A 6,001-frame ring holds 60 seconds at 100 Hz including both endpoints. Keep longer recordings separately. For irregular messages whose actual timestamps must be retained, build ordered `XYSeries.of` snapshots and drive replay with the application's time window. A fixed-period ring would change those timestamps.

## Data check

Save this block as `MigrationCheck.java` in a scratch directory. It runs with the Plotify JAR alone on Java 17. Port these assertions into the product's tests using the product's actual data adapter. Run the same recording through the original implementation to verify its intended semantics.

```java
import dev.plotify.ChartFilter;
import dev.plotify.LiveBuffer;
import dev.plotify.Range;
import dev.plotify.XYSeries;
import java.util.List;

public class MigrationCheck {
    public static void main(String[] args) {
        XYSeries channel = XYSeries.of("Voltage",
                new double[]{0, 10, 10, 20, 30, 40},
                new double[]{1, 2, 99, Double.NaN, 4, 5});
        var view = ChartFilter.all().withXRange(10, 30).apply(channel);
        check(view.size() == 3 && view.sourceIndex(2) == 4, "inclusive bounds");
        check(view.x(0) == view.x(1) && view.y(1) == 99, "duplicate and spike");
        check(view.connected(0, 1) && !view.connected(1, 2), "missing row");
        check(view.yBounds().equals(new Range(2, 99)), "extrema");
        var slice = view.window(new Range(30, 30));
        check(slice.sourceIndex(slice.nearest(30)) == 4, "linked table ID");
        check(ChartFilter.all().withSeries().apply(channel).nearest(10) == -1, "hidden");

        LiveBuffer input = new LiveBuffer(List.of("A", "B"), 1000, 10, 3);
        for (int i = 0; i < 4; i++) input.append(i, -i);
        var capture = input.snapshot();
        input.append(4, -4);
        check(capture.firstMillis() == 1010 && capture.lastMillis() == 1030, "ring");
        check(capture.chart().series().get(1).y(0) == -1, "immutable snapshot");
        var clock = capture.replayClock();
        clock.speed(4, 0);
        clock.play(true, 0);
        check(clock.windowAt(5_000_000L, 20).equals(new Range(1010, 1030)), "4x replay");
        System.out.println("Migration data checks passed");
    }

    static void check(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
```

From the extracted kit root, set `CHECK` to the saved file's path and run the following.

```sh
jar=repository/dev/plotify/plotify-swt/1.0.1/plotify-swt-1.0.1.jar
java -cp "$jar" "${CHECK:?Set CHECK to the path of MigrationCheck.java}"
```

Expected output is `Migration data checks passed`. This checks the data model. Continue with the [application and packaging checks](jfreechart-migration.md#5-verify-and-retire-dependencies).
