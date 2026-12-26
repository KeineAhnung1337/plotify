package example;

import dev.plotify.ReplayClock;
import dev.plotify.SeriesView;
import dev.plotify.XYSeries;
import dev.plotify.swt.ChartStyle;
import dev.plotify.swt.TimeSeriesGrid;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;

/** An e4 part that uses only the public packages of the installed Plotify bundle. */
public final class ReplayPart {
    private static final int FRAMES = 30_000, STEP_MS = 10, WINDOW_MS = 5_000;
    private final ReplayClock clock = new ReplayClock(0, FRAMES, STEP_MS);
    private TimeSeriesGrid grid;

    @PostConstruct
    public void create(Composite parent) {
        parent.setLayout(new FillLayout());
        grid = new TimeSeriesGrid(parent, SWT.NONE);
        grid.setChartStyle(ChartStyle.system().withSeriesColor("Message 1", 0x3684ed));
        grid.addListener(SWT.Modify, e -> {
            if (e.data instanceof RuntimeException error) {
                System.getLogger(ReplayPart.class.getName()).log(System.Logger.Level.ERROR, "Loading failed", error);
                return;
            }
            long now = System.nanoTime();
            clock.seek(WINDOW_MS / STEP_MS, now);
            clock.play(true, now);
            grid.setPlaybackWindow(clock.windowAt(now, WINDOW_MS));
            grid.play(t -> clock.windowAt(t, WINDOW_MS), 33);
        });
        grid.loadSeries(ReplayPart::recording);
    }

    /** Runs on Plotify's worker. Replace this method with the product's recording reader. */
    private static List<SeriesView> recording() {
        var channels = new ArrayList<SeriesView>();
        for (int id = 1; id <= 40; id++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            double[] values = new double[FRAMES];
            for (int i = 0; i < FRAMES; i++) {
                double t = i * STEP_MS / 1000.0;
                values[i] = 50 + 10 * Math.sin(t * (id * 0.1 + 1)) + 3 * Math.cos(t * 9 + id);
            }
            channels.add(XYSeries.regular("Message " + id, 0, STEP_MS, values).view());
        }
        return channels;
    }

    @PreDestroy
    public void dispose() {
        if (grid != null && !grid.isDisposed()) grid.dispose();
    }
}
