package dev.plotify;

import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.IntToDoubleFunction;

/**
 * An immutable sequence ordered by nondecreasing x. A NaN y marks a gap.
 * Construct large series off the UI thread, then reuse them across charts and filters.
 */
public final class XYSeries {
    private final String name;
    private final double[] xs;
    private final double[] ys;
    private final double start;
    private final double step;
    private final SeriesView full;

    public static XYSeries of(String name, double[] x, double[] y) {
        return new XYSeries(name, Objects.requireNonNull(x), y.clone(), 0, 0);
    }

    /** Equally spaced x values, stored without an x array. */
    public static XYSeries regular(String name, double start, double step, double... y) {
        if (!Double.isFinite(start) || !Double.isFinite(step) || step <= 0) {
            throw new IllegalArgumentException("Expected a finite start and positive finite step");
        }
        return new XYSeries(name, null, y.clone(), start, step);
    }

    /** Read regular data in index order directly into the final primitive array. */
    public static XYSeries generate(String name, double start, double step, int count, IntToDoubleFunction reader) {
        if (count < 0 || !Double.isFinite(start) || !Double.isFinite(step) || step <= 0) {
            throw new IllegalArgumentException("Invalid count, start or sample interval");
        }
        Objects.requireNonNull(reader);
        double[] values = new double[count];
        for (int i = 0; i < count; i++) {
            if ((i & 4095) == 0 && Thread.currentThread().isInterrupted()) throw new CancellationException();
            values[i] = reader.applyAsDouble(i);
        }
        return new XYSeries(name, null, values, start, step);
    }

    // For library-owned buffers only. No caller may retain a mutable reference.
    static XYSeries ownedRegular(String name, long start, int step, double[] values) {
        return new XYSeries(name, null, values, start, step);
    }

    boolean regular() { return xs == null; }
    double position(double x) { return (x - start) / step; }

    private XYSeries(String name, double[] x, double[] y, double start, double step) {
        if (name.isBlank()) throw new IllegalArgumentException("Series names cannot be blank");
        if (x != null && x.length != y.length) throw new IllegalArgumentException("X and Y lengths differ");
        this.name = name;
        this.start = start;
        this.step = step;
        this.xs = x == null ? null : x.clone();
        this.ys = y;
        double previous = Double.NEGATIVE_INFINITY;
        boolean gaps = false;
        for (int i = 0; i < size(); i++) {
            double current = x(i);
            if (!Double.isFinite(current) || current < previous) {
                throw new IllegalArgumentException("X must be finite and sorted at index " + i);
            }
            if (Double.isInfinite(ys[i])) throw new IllegalArgumentException("Infinite Y at index " + i);
            previous = current;
            gaps |= Double.isNaN(ys[i]);
        }
        full = SeriesView.full(this, gaps);
    }

    public String name() { return name; }
    public int size() { return ys.length; }
    public double y(int index) { return ys[index]; }
    public double x(int index) {
        Objects.checkIndex(index, ys.length);
        return xs == null ? start + index * step : xs[index];
    }

    /** Excludes missing values and retains original row numbers. */
    public SeriesView view() { return full; }
}
