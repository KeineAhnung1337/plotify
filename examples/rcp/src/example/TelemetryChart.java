package example;

import dev.plotify.ChartFilter;
import dev.plotify.LiveBuffer;
import dev.plotify.ReplayClock;
import dev.plotify.swt.TimeSeriesGrid;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

/** One SWT control for a live receiver, frozen recordings and replay. */
public final class TelemetryChart {
    private final LiveBuffer input;
    private final TimeSeriesGrid grid;

    /** Construct inside createPartControl or @PostConstruct. The parent supplies layout. */
    public TelemetryChart(Composite parent, List<String> channelNames, long firstMillis) {
        input = new LiveBuffer(channelNames, firstMillis, 10, 6001);
        grid = new TimeSeriesGrid(parent, SWT.NONE);
        grid.setReverseDragResetsZoom(true);
        live(5000);
    }

    /** Use on the SWT thread to attach listeners, apply styles or set layout data. */
    public TimeSeriesGrid control() {
        return grid;
    }

    /** Call on the receiver thread once per 10 ms frame in channelNames order. */
    public void receive(double[] values) {
        input.append(values);
    }

    /** Call from an application job. The same snapshot can be passed to either display method. */
    public LiveBuffer.Snapshot capture() {
        return input.snapshot();
    }

    /** SWT thread only. */
    public void live(int windowMillis) {
        grid.setTimeZoomOnly(true);
        grid.follow(input, windowMillis, 30);
    }

    /** SWT thread only. */
    public void showStatic(LiveBuffer.Snapshot recording) {
        grid.pause();
        grid.setTimeZoomOnly(false);
        grid.setSeries(recording.chart().filter(ChartFilter.all()));
        grid.fitToData();
    }

    /** SWT thread only. */
    public void replay(LiveBuffer.Snapshot recording, double speed) {
        if (recording.size() < 2) {
            showStatic(recording);
            return;
        }
        showStatic(recording);
        ReplayClock clock = recording.replayClock();
        int span = (int) Math.min(5000L, recording.lastMillis() - recording.firstMillis());
        long now = System.nanoTime();
        clock.speed(speed, now);
        clock.play(true, now);
        grid.setPlaybackWindow(clock.windowAt(now, span));
        grid.playAtRate(t -> clock.windowAt(t, span), 30);
    }
}
