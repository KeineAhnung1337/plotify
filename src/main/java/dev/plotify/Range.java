package dev.plotify;

/** A closed numeric interval. Both ends are included, even when equal. */
public record Range(double min, double max) {
    public Range {
        if (!Double.isFinite(min) || !Double.isFinite(max) || min > max) {
            throw new IllegalArgumentException("Expected finite bounds with minimum ≤ maximum");
        }
    }

    public boolean contains(double value) { return value >= min && value <= max; }
    public double span() { return max - min; }

    /** Linear interpolation with exact endpoints, including for very wide intervals. */
    public double at(double fraction) {
        if (fraction == 0) return min;
        if (fraction == 1) return max;
        return Double.isFinite(span()) ? min + span() * fraction : min * (1 - fraction) + max * fraction;
    }
}
