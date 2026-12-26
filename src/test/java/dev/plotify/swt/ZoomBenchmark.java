package dev.plotify.swt;

import dev.plotify.Chart;
import dev.plotify.ChartFactory;
import dev.plotify.ChartFilter;
import dev.plotify.Range;
import dev.plotify.demo.LargeSeriesDemo;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/** Separate initial load, sampling, and full off-screen draw timings for one large series. */
public final class ZoomBenchmark {
    private static volatile Object sink;

    public static void main(String[] args) {
        long start = System.nanoTime();
        var input = LargeSeriesDemo.recording();
        System.out.printf(Locale.US, "%,d readings, %.1f ms initial generation and indexing%n",
                input.size(), (System.nanoTime() - start) / 1e6);
        Chart chart = ChartFactory.createXYLineChart("Sensor", "ms", "Value", input);
        var data = chart.filter(ChartFilter.all());
        Range full = Scale.domain(data);
        Range[] windows = new Range[80];
        for (int i = 0; i < windows.length; i++) {
            double factor = Math.pow(.72, Math.min(i, 80 - i));
            windows[i] = Scale.zoom(full, full, .43, factor);
        }
        measure("Full range sampling", i -> sink = input.view().sample(full, 1280));
        measure("Changing zoom sampling", i -> sink = input.view().sample(windows[i % windows.length], 1280));
        if (Boolean.getBoolean("plotify.headless")) return;
        Display display = new Display();
        try {
            Shell shell = new Shell(display);
            Image image = new Image(display, 1280, 640);
            GC gc = new GC(image);
            try (Theme theme = new Theme(shell)) {
                measure("Full range SWT draw", i -> {
                    var p = new ChartPainter(theme, chart, ChartFilter.all(), 1280, 640);
                    p.draw(gc, data, full, true);
                    sink = p;
                });
                measure("Changing zoom SWT draw", i -> {
                    var p = new ChartPainter(theme, chart, ChartFilter.all(), 1280, 640);
                    p.draw(gc, data, windows[i % windows.length], true);
                    sink = p;
                });
            } finally {
                gc.dispose();
                image.dispose();
                shell.dispose();
            }
        } finally {
            display.dispose();
        }
    }

    private static void measure(String label, IntConsumer operation) {
        for (int i = 0; i < 80; i++) operation.accept(i);
        long[] times = new long[240];
        for (int i = 0; i < times.length; i++) {
            long start = System.nanoTime();
            operation.accept(i);
            times[i] = System.nanoTime() - start;
        }
        Arrays.sort(times);
        System.out.printf(Locale.US, "%-24s median %.3f ms    p95 %.3f ms%n", label, times[120]/1e6, times[227]/1e6);
    }
}
