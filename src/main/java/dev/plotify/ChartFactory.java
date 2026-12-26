package dev.plotify;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Factory for SWT-independent charts. Use epoch milliseconds for time series. */
public final class ChartFactory {
    private ChartFactory() {}

    public static Chart createXYLineChart(String title, String x, String y, XYSeries... series) {
        return new Chart(title, x, y, ChartType.LINE, List.of(series), null);
    }

    public static Chart createTimeSeriesChart(String title, String x, String y,
                                              DateTimeFormatter format, XYSeries... series) {
        if (format.getZone() == null) throw new IllegalArgumentException("Set a zone with DateTimeFormatter.withZone");
        return createXYLineChart(title, x, y, series)
                .withXFormatter(value -> format.format(Instant.ofEpochMilli(Math.round(value))));
    }

    public static Chart createScatterPlot(String title, String x, String y, XYSeries... series) {
        return createXYLineChart(title, x, y, series).withType(ChartType.SCATTER);
    }

    public static Chart createAreaChart(String title, String x, String y, XYSeries... series) {
        return createXYLineChart(title, x, y, series).withType(ChartType.AREA);
    }

    public static Chart createBarChart(String title, String x, String y, XYSeries... series) {
        return createXYLineChart(title, x, y, series).withType(ChartType.BAR);
    }
}
