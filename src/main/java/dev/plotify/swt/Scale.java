package dev.plotify.swt;

import dev.plotify.Range;
import dev.plotify.SeriesView;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

final class Scale {
    private Scale() {}

    static Range domain(List<SeriesView> views) {
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (SeriesView view : views) {
            if (view.size() == 0) continue;
            min = Math.min(min, view.x(0));
            max = Math.max(max, view.x(view.size() - 1));
        }
        return expand(min, max);
    }

    static Range expand(double min, double max) {
        if (min > max) return new Range(0, 1);
        if (min == max) {
            double padding = Math.max(0.5, Math.ulp(min) * 8);
            return new Range(Math.max(-Double.MAX_VALUE, min - padding),
                             Math.min(Double.MAX_VALUE, max + padding));
        }
        return new Range(min, max);
    }

    /** Stable limits across resizing, focus changes and history restores. */
    static Range gridLevels(Range bounds) {
        if (bounds == null) return new Range(0, 1);
        Range expanded = expand(bounds.min(), bounds.max());
        double step = step(expanded, 6);
        double min = Math.floor(expanded.min() / step) * step;
        double max = Math.ceil(expanded.max() / step) * step;
        if (!(max > min) || !Double.isFinite(min) || !Double.isFinite(max)) return expanded;
        return new Range(Math.min(min, expanded.min()), Math.max(max, expanded.max()));
    }

    static Range zoom(Range full, Range current, double fraction, double factor) {
        double width = current.span() * factor;
        if (width >= full.span()) return full;
        double start = current.min() + fraction * (current.span() - width);
        return clamp(full, start, width, current);
    }

    static Range clamp(Range full, double start, double width, Range fallback) {
        double left = Math.max(full.min(), Math.min(start, full.max() - width));
        double right = Math.min(full.max(), left + width);
        if (right <= left || !Double.isFinite(left) || !Double.isFinite(right)) return fallback;
        return new Range(left, right);
    }

    static double step(Range values, int intervals) {
        double raw = values.span() / Math.max(1, intervals);
        if (!Double.isFinite(raw) || raw <= 0) return 1;
        double unit = Math.pow(10, Math.floor(Math.log10(raw)));
        double scaled = raw / unit;
        double tick = unit * (scaled <= 1 ? 1 : scaled <= 2 ? 2 : scaled <= 5 ? 5 : 10);
        return tick == 0 || !Double.isFinite(tick) ? raw : tick;
    }

    static DecimalFormat format(double step, Range range) {
        double magnitude = Math.max(Math.abs(range.min()), Math.abs(range.max()));
        String pattern = magnitude >= 1e9 || step < 1e-6 ? "0.########E0" : "#,##0";
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.ROOT));
        if (pattern.equals("#,##0")) {
            format.setMaximumFractionDigits(Math.max(0, (int) -Math.floor(Math.log10(step))));
        }
        return format;
    }

    /** Relative time labels for a cached grid axis. Keep the same unit across each row. */
    static String[] timeLabels(double spanMillis, int ticks) {
        boolean millis = spanMillis < 1000;
        double span = millis ? spanMillis : spanMillis / 1000;
        String suffix = millis ? " ms" : " s";
        DecimalFormat format = new DecimalFormat("0.###", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setMaximumFractionDigits(Math.max(0, Math.min(9, 3 - (int) Math.floor(Math.log10(span)))));
        String[] labels = new String[ticks + 1];
        for (int j = 0; j <= ticks; j++) labels[j] = format.format(span * ((j - ticks) / (double) ticks)) + suffix;
        return labels;
    }

    static double fraction(double value, Range range) {
        if (Double.isInfinite(range.span())) {
            return (value / 2 - range.min() / 2) / (range.max() / 2 - range.min() / 2);
        }
        return (value - range.min()) / range.span();
    }
}
