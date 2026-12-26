package dev.plotify.demo;

import java.util.Arrays;
import java.util.Locale;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/** Five seconds of real SWT paint events after warm-up, including worker handoff. */
public final class ReplayBenchmark {
    private ReplayBenchmark() {}

    public static void main(String[] args) throws InterruptedException {
        MessageReplay data = new MessageReplay();
        Display display = new Display();
        try {
            Shell shell = new Shell(display, SWT.NO_TRIM);
            ReplayPanel panel = new ReplayPanel(shell, data);
            shell.setSize(1380, 800);
            shell.open();
            pump(display, System.nanoTime() + 1_000_000_000L);
            long[] times = new long[1000];
            long[] paintStart = {0};
            int[] n = {0};
            System.out.println("Renderer " + panel.plot.getRenderer() + ", fallback " + panel.plot.getOpenGlFailure());
            var target = panel.plot.getChildren().length == 0 ? panel.plot : panel.plot.getChildren()[0];
            display.addFilter(SWT.Paint, event -> {
                if (event.widget == target) paintStart[0] = System.nanoTime();
            });
            target.addPaintListener(e -> {
                if (n[0] < times.length) times[n[0]++] = System.nanoTime() - paintStart[0];
            });
            double first = panel.plot.getVisibleRange().max();
            long start = System.nanoTime();
            pump(display, start + 5_000_000_000L);
            double seconds = (System.nanoTime() - start) / 1e9;
            double advanced = panel.plot.getVisibleRange().max() - first;
            if (n[0] == 0 || advanced <= 0 || panel.plot.getSeries().size() != 40) {
                throw new IllegalStateException("Expected 40 moving plots on a visible graphical display");
            }
            Arrays.sort(times, 0, n[0]);
            System.out.printf(Locale.US,
                    "40 plots, 100 Hz each, %.0f s window, %d processors, %d MiB heap%n" +
                    "%d paints in %.3f s (%.1f/s), replay advanced %.3f s, UI paint median %.3f ms, p95 %.3f ms%n",
                    panel.plot.getVisibleRange().span() / 1000, Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() / 1048576,
                    n[0], seconds, n[0] / seconds, advanced / 1000,
                    times[n[0] / 2] / 1e6, times[(int) Math.ceil(n[0] * .95) - 1] / 1e6);
            shell.dispose();
        } finally {
            display.dispose();
        }
    }

    private static void pump(Display display, long end) throws InterruptedException {
        while (System.nanoTime() < end) if (!display.readAndDispatch()) Thread.sleep(1);
    }
}
