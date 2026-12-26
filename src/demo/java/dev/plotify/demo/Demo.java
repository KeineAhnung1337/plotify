package dev.plotify.demo;

import dev.plotify.Chart;
import dev.plotify.ChartFactory;
import dev.plotify.XYSeries;
import dev.plotify.swt.ChartCanvas;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.SWT;

/** Standalone SWT demo. The RCP application owns its own Display. */
public final class Demo {
    private Demo() {}

    public static Chart production(int points) {
        return ChartFactory.createTimeSeriesChart("Power generation", "Time (UTC)", "Output (MW)",
                DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC),
                readings("North ridge", points, 0, 68),
                readings("West field", points, 1, 44),
                readings("South bank", points, 2, 27));
    }

    private static XYSeries readings(String name, int count, int id, double baseline) {
        double[] output = new double[count];
        for (int i = 0; i < count; i++) {
            double t = (double) i / (count - 1);
            double p = id * 1.8;
            double signal = 8 * Math.sin(13 * t + p) - 6 * Math.cos(24 * t - p)
                    + 3 * Math.sin(81 * t + p) + 2 * Math.cos(143 * t - p)
                    + 0.9 * Math.sin(310 * t + p) + 0.6 * Math.cos(722 * t - p);
            output[i] = baseline + signal + 8 * t;
        }
        output[count * (3 + id) / 8] += 14;
        return XYSeries.regular(name, Instant.parse("2025-01-01T06:00:00Z").toEpochMilli(),
                43_200_000d / (count - 1), output);
    }

    public static void main(String[] args) {
        Chart chart = production(400_000);
        Display display = new Display();
        try {
            Shell shell = new Shell(display);
            shell.setText("Plotify  ·  SWT chart demo");
            shell.setLayout(new FillLayout());
            new ChartCanvas(shell, SWT.NONE, chart);
            shell.setSize(1100, 660);
            shell.open();
            while (!shell.isDisposed()) {
                if (!display.readAndDispatch()) display.sleep();
            }
        } finally {
            display.dispose();
        }
    }
}
