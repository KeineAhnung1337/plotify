package dev.plotify.swt;

import dev.plotify.Chart;
import dev.plotify.ChartFilter;
import dev.plotify.ChartFactory;
import dev.plotify.ChartType;
import dev.plotify.Range;
import dev.plotify.XYSeries;
import dev.plotify.demo.Demo;
import java.util.Arrays;
import java.util.Locale;
import java.util.SplittableRandom;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/** Repeatable local smoke benchmark. Timings are descriptive, never pass/fail criteria. */
public final class Benchmark {
    private static volatile Object result;
    private static final int WIDTH = 1024, HEIGHT = 540;

    public static void main(String[] args) {
        int n = Integer.getInteger("plotify.points", 1_000_000);
        Chart chart = Boolean.getBoolean("plotify.noise") ? noise(n) : Demo.production(n);
        var all = chart.filter(ChartFilter.all());
        Range domain = Scale.domain(all);
        System.out.printf(Locale.US, "%,d x 3 points, %dx%d, %d processors, %d MiB heap%n",
                n, WIDTH, HEIGHT, Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory() / (1024 * 1024));
        ChartFilter x = ChartFilter.all().withXRange(domain.min() + 5000, domain.max() - 5000);
        ChartFilter y = ChartFilter.all().withYRange(25, 70);
        measure("X filter", 500, () -> result = chart.filter(x));
        measure("Y filter and index", 35, () -> result = chart.filter(y));
        measure("Sample for 1024 columns", 120, () -> {
            for (var v : all) result = v.sample(domain, WIDTH);
        });
        if (Boolean.getBoolean("plotify.headless")) return;
        Display display = new Display();
        try {
            Shell shell = new Shell(display);
            Image image = new Image(display, WIDTH, HEIGHT);
            GC gc = new GC(image);
            try (Theme theme = new Theme(shell)) {
                for (ChartType type : ChartType.values()) {
                    Chart plot = chart.withType(type);
                    measure(type + " SWT redraw", 40, () -> {
                        var painter = new ChartPainter(theme, plot, ChartFilter.all(), WIDTH, HEIGHT);
                        painter.draw(gc, all, domain, true);
                        result = painter;
                    });
                }
                var filtered = chart.filter(y);
                measure("Filtered SWT line redraw", 40, () -> {
                    var painter = new ChartPainter(theme, chart, y, WIDTH, HEIGHT);
                    painter.draw(gc, filtered, domain, true);
                    result = painter;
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

    private static Chart noise(int count) {
        var rng = new SplittableRandom(56789);
        XYSeries[] inputs = new XYSeries[3];
        for (int i = 0; i < inputs.length; i++) {
            double[] values = new double[count];
            for (int j = 0; j < count; j++) values[j] = rng.nextDouble(100);
            inputs[i] = XYSeries.regular("Input " + i, 0, 1, values);
        }
        return ChartFactory.createXYLineChart("Noise", "Sample", "Magnitude", inputs);
    }

    private static void measure(String name, int count, Runnable operation) {
        for (int i = 0; i < 10; i++) operation.run();
        long[] times = new long[count];
        for (int i = 0; i < count; i++) {
            long start = System.nanoTime();
            operation.run();
            times[i] = System.nanoTime() - start;
        }
        Arrays.sort(times);
        System.out.printf(Locale.US, "%-25s median %8.3f ms    p95 %8.3f ms%n",
                name, times[count / 2] / 1e6, times[(int) Math.ceil(count * .95) - 1] / 1e6);
    }
}
