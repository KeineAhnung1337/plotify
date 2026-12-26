package dev.plotify;

import java.util.Set;
import java.util.Objects;

/**
 * Immutable selection. Null fields mean unrestricted. An empty set selects no series.
 * Predicates run against original rows and must be thread safe when used with SWT.
 */
public record ChartFilter(Set<String> series, Range xRange, Range yRange, PointPredicate predicate) {
    @FunctionalInterface
    public interface PointPredicate {
        boolean test(XYSeries source, int index);
    }

    public ChartFilter {
        if (series != null) series = Set.copyOf(series);
    }

    public static ChartFilter all() { return new ChartFilter(null, null, null, null); }

    public ChartFilter withSeries(String... names) {
        return new ChartFilter(Set.of(names), xRange, yRange, predicate);
    }

    public ChartFilter withXRange(double min, double max) {
        return new ChartFilter(series, new Range(min, max), yRange, predicate);
    }

    public ChartFilter withYRange(double min, double max) {
        return new ChartFilter(series, xRange, new Range(min, max), predicate);
    }

    /** Adds a condition, ANDing it with any existing predicate. */
    public ChartFilter where(PointPredicate condition) {
        Objects.requireNonNull(condition);
        return new ChartFilter(series, xRange, yRange, predicate == null ? condition
                : (s, i) -> predicate.test(s, i) && condition.test(s, i));
    }

    public boolean includes(String name) { return series == null || series.contains(name); }

    public SeriesView apply(XYSeries source) {
        if (!includes(source.name())) return source.view().slice(0, 0);
        SeriesView selected = xRange == null ? source.view() : source.view().window(xRange);
        if (yRange == null && predicate == null) return selected;
        return selected.select(yRange, predicate);
    }
}
