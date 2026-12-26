package dev.plotify.demo;

import dev.plotify.swt.TimeSeriesGrid;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;

/** Time each synthetic wheel event through the next paint on a visible SWT grid. */
public final class GridZoomBenchmark {
    private GridZoomBenchmark() {}

    public static void main(String[] args) throws InterruptedException {
        var recording = LargeSeriesDemo.recording().view();
        Display display = new Display();
        try {
            Shell shell = new Shell(display, SWT.NO_TRIM);
            shell.setLayout(new FillLayout());
            TimeSeriesGrid grid = new TimeSeriesGrid(shell, SWT.NONE);
            grid.setSeries(List.of(recording));
            grid.fitToData();
            shell.setSize(1280, 640);
            shell.open();
            long warmup = System.nanoTime() + 1_000_000_000L;
            while (System.nanoTime() < warmup) pump(display);

            var surface = grid.getChildren().length == 0 ? grid : grid.getChildren()[0];
            long[] lastPaint = {0};
            surface.addPaintListener(e -> lastPaint[0] = System.nanoTime());
            long[] times = new long[120];
            for (int step = 0; step < 180; step++) {
                Event wheel = new Event();
                wheel.x = 560;
                wheel.y = 320;
                wheel.count = step % 60 < 30 ? 1 : -1;
                var before = grid.getVisibleRange();
                long start = System.nanoTime();
                surface.notifyListeners(SWT.MouseWheel, wheel);
                if (before.equals(grid.getVisibleRange())) throw new IllegalStateException("Wheel did not change range");
                while (lastPaint[0] <= start) {
                    if (System.nanoTime() - start > 5_000_000_000L) throw new IllegalStateException("No paint");
                    pump(display);
                }
                if (step >= 60) times[step - 60] = lastPaint[0] - start;
            }
            Arrays.sort(times);
            System.out.printf(Locale.US,
                    "%s, %,d readings, 1280x640, %d processors, %d MiB heap%n" +
                    "Wheel to next grid paint, %d steps, median %.3f ms, p95 %.3f ms%n",
                    grid.getRenderer(), recording.size(), Runtime.getRuntime().availableProcessors(),
                    Runtime.getRuntime().maxMemory() / 1048576, times.length,
                    times[times.length / 2] / 1e6, times[(int) Math.ceil(times.length * .95) - 1] / 1e6);
            shell.dispose();
        } finally {
            display.dispose();
        }
    }

    private static void pump(Display display) throws InterruptedException {
        if (!display.readAndDispatch()) Thread.sleep(1);
    }
}
