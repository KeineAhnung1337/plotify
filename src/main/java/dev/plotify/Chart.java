package dev.plotify;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleFunction;

/** Immutable chart definition. The optional x formatter is used by ticks and the cursor. */
public record Chart(String title, String xLabel, String yLabel, ChartType type,
                    List<XYSeries> series, DoubleFunction<String> xFormatter) {
    public Chart {
        Objects.requireNonNull(title);
        Objects.requireNonNull(xLabel);
        Objects.requireNonNull(yLabel);
        Objects.requireNonNull(type);
        series = List.copyOf(series);
        var names = new HashSet<String>();
        for (XYSeries s : series) {
            if (!names.add(s.name())) throw new IllegalArgumentException("Duplicate series: " + s.name());
        }
    }

    public Chart withType(ChartType type) {
        return new Chart(title, xLabel, yLabel, type, series, xFormatter);
    }

    public Chart withXFormatter(DoubleFunction<String> formatter) {
        return new Chart(title, xLabel, yLabel, type, series, formatter);
    }

    /** One exact view for each source series, including empty views for hidden series. */
    public List<SeriesView> filter(ChartFilter filter) {
        return series.stream().map(filter::apply).toList();
    }
}
