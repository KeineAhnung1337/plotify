package dev.plotify;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/**
 * An immutable, exact selection. All public indices are relative to this view.
 * Windows share the data and extrema index. Sampling only affects drawing.
 */
public final class SeriesView {
    private final Index index;
    private final int offset;
    private final int size;

    private SeriesView(Index index, int offset, int size) {
        this.index = index;
        this.offset = offset;
        this.size = size;
    }

    static SeriesView full(XYSeries source, boolean gaps) {
        if (!gaps) return new SeriesView(new Index(source, null, source.size()), 0, source.size());
        Rows rows = new Rows(source.size());
        for (int i = 0; i < source.size(); i++) {
            if (!Double.isNaN(source.y(i))) rows.add(i);
        }
        return indexed(source, rows);
    }

    private static SeriesView indexed(XYSeries source, Rows rows) {
        return new SeriesView(new Index(source, rows, rows.size), 0, rows.size);
    }

    public XYSeries source() { return index.source; }
    public int size() { return size; }

    /** Exact extrema of the retained values, or null for an empty selection. */
    public Range yBounds() {
        if (size == 0) return null;
        Extrema extrema = new Extrema(index);
        index.query(offset, offset + size, extrema);
        return new Range(extrema.low, extrema.high);
    }
    public int sourceIndex(int i) { return index.row(offset + Objects.checkIndex(i, size)); }
    public double x(int i) { return source().x(sourceIndex(i)); }
    public double y(int i) { return source().y(sourceIndex(i)); }

    /** True when no missing or excluded source row separates two retained samples. */
    public boolean connected(int i, int j) {
        return sourceIndex(j) - sourceIndex(i) == j - i;
    }

    SeriesView slice(int start, int end) {
        return start == 0 && end == size ? this : new SeriesView(index, offset + start, end - start);
    }

    SeriesView select(Range yRange, ChartFilter.PointPredicate predicate) {
        if (size == 0) return this;
        // A contiguous selection can share the original index, even with rejected ends.
        Rows rows = null;
        int first = 0;
        int count = 0;
        XYSeries series = source();
        for (int i = 0; i < size; i++) {
            if ((i & 4095) == 0) checkCancellation();
            int row = index.row(offset + i);
            if ((yRange == null || yRange.contains(series.y(row)))
                    && (predicate == null || predicate.test(series, row))) {
                if (count == 0) first = i;
                if (rows == null && i != first + count) {
                    rows = new Rows(size - first);
                    for (int j = first; j < first + count; j++) {
                        if ((j & 4095) == 0) checkCancellation();
                        rows.add(index.row(offset + j));
                    }
                }
                if (rows != null) rows.add(row);
                count++;
            }
        }
        return rows == null ? slice(first, first + count) : indexed(series, rows);
    }

    private static void checkCancellation() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private int bound(double x, int lo, boolean upper) {
        int hi = size;
        // Constant-time lookup for regular, contiguous views. Check both neighbors
        // before accepting an estimate to handle rounding and repeated timestamps.
        if (index.rows == null && source().regular() && lo < hi) {
            double pos = source().position(x) - offset;
            int candidate = (int) Math.max(lo, Math.min(hi, upper ? Math.floor(pos) + 1 : Math.ceil(pos)));
            if ((candidate == lo || (upper ? x(candidate - 1) <= x : x(candidate - 1) < x))
                    && (candidate == hi || (upper ? x(candidate) > x : x(candidate) >= x))) return candidate;
        }
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            double value = x(mid);
            if (value < x || (upper && value == x)) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** Inclusive O(log n) window, retaining all duplicate x values at its edges. */
    public SeriesView window(Range domain) {
        int start = bound(domain.min(), 0, false);
        return slice(start, bound(domain.max(), start, true));
    }

    /** Nearest retained x value, or -1 if this view is empty. Ties prefer the earlier row. */
    public int nearest(double x) {
        int right = bound(x, 0, false);
        if (right == size) return size - 1;
        if (right == 0 || x(right) - x < x - x(right - 1)) return right;
        return right - 1;
    }

    /**
     * Return at most four indices per horizontal pixel in source order. Each
     * bucket retains first, minimum, maximum and last, without duplicates.
     */
    public int[] sample(Range domain, int pixels) {
        if (pixels <= 0) throw new IllegalArgumentException("Positive width required");
        int first = bound(domain.min(), 0, false);
        int end = bound(domain.max(), first, true);
        int[] result = new int[(int) Math.min(end - first, 4L * pixels)];
        int count = sampleInto(domain, pixels, result, first, end);
        return count == result.length ? result : Arrays.copyOf(result, count);
    }

    /** Reuse a caller-owned buffer of at least four indices per pixel. Returns the count written. */
    public int sampleInto(Range domain, int pixels, int[] result) {
        if (pixels <= 0 || result.length < 4L * pixels) throw new IllegalArgumentException("Need four slots per pixel");
        int first = bound(domain.min(), 0, false);
        return sampleInto(domain, pixels, result, first, bound(domain.max(), first, true));
    }

    private int sampleInto(Range domain, int pixels, int[] result, int first, int end) {
        if (end - first <= pixels) {
            for (int i = 0; i < end - first; i++) result[i] = first + i;
            return end - first;
        }
        Extrema extrema = new Extrema(index);
        int count = 0;
        double stride = domain.span() / pixels;
        for (int col = 1; first < end; col++) {
            int limit = col == pixels ? end :
                    Math.min(end, bound(Double.isFinite(stride) ? domain.min() + stride * col
                            : domain.at((double) col / pixels), first, false));
            if (limit == first) continue;
            if (limit - first <= 4) {
                while (first < limit) result[count++] = first++;
                continue;
            }
            index.query(offset + first, offset + limit, extrema);
            int a = Math.min(extrema.min, extrema.max) - offset;
            int b = Math.max(extrema.min, extrema.max) - offset;
            result[count++] = first;
            if (a > first && a < limit - 1) result[count++] = a;
            if (b != a && b > first && b < limit - 1) result[count++] = b;
            result[count++] = limit - 1;
            first = limit;
        }
        return count;
    }

    // Allocate 16 KiB pages as matches arrive. This avoids an input-sized
    // scratch buffer and a second copy for sparse or cancelled filters.
    private static final class Rows {
        static final int PAGE = 4096;
        final int[][] pages;
        final int capacity;
        int size;

        Rows(int capacity) {
            this.capacity = capacity;
            pages = new int[(int) ((capacity + PAGE - 1L) / PAGE)][];
        }

        void add(int row) {
            int page = size / PAGE;
            int pos = size % PAGE;
            if (pos == 0) pages[page] = new int[Math.min(capacity - size, PAGE)];
            pages[page][pos] = row;
            size++;
        }

        int get(int i) { return pages[i / PAGE][i % PAGE]; }
    }

    // One leaf per 64 values. The compact tree uses two ints per node,
    // about 0.25 bytes per value, and never boxes a sample.
    private static final class Index {
        static final int BLOCK = 64;
        final XYSeries source;
        final Rows rows;
        final int leaves;
        final int[] mins;
        final int[] maxs;

        Index(XYSeries source, Rows rows, int size) {
            this.source = source;
            this.rows = rows;
            leaves = (int) ((size + BLOCK - 1L) / BLOCK);
            mins = new int[2 * leaves];
            maxs = new int[2 * leaves];
            Extrema extrema = new Extrema(this);
            for (int leaf = 0; leaf < leaves; leaf++) {
                if ((leaf & 255) == 0) checkCancellation();
                int start = leaf * BLOCK;
                extrema.reset(start);
                int end = start + Math.min(size - start, BLOCK);
                for (int i = start + 1; i < end; i++) extrema.add(i);
                mins[leaves + leaf] = extrema.min;
                maxs[leaves + leaf] = extrema.max;
            }
            for (int i = leaves - 1; i > 0; i--) {
                int left = 2 * i;
                int right = left + 1;
                mins[i] = y(mins[left]) <= y(mins[right]) ? mins[left] : mins[right];
                maxs[i] = y(maxs[left]) >= y(maxs[right]) ? maxs[left] : maxs[right];
            }
        }

        int row(int i) { return rows == null ? i : rows.get(i); }
        double y(int i) { return source.y(row(i)); }

        // Scan only the partial blocks at either end. Query full blocks via the tree.
        void query(int from, int to, Extrema out) {
            out.reset(from);
            while (from < to && from % BLOCK != 0) out.add(from++);
            while (from < to && to % BLOCK != 0) out.add(--to);
            int l = leaves + from / BLOCK;
            int r = leaves + to / BLOCK;
            while (l < r) {
                if ((l & 1) != 0) {
                    out.add(mins[l]);
                    out.add(maxs[l++]);
                }
                if ((r & 1) != 0) {
                    out.add(mins[--r]);
                    out.add(maxs[r]);
                }
                l /= 2;
                r /= 2;
            }
        }
    }

    private static final class Extrema {
        final Index index;
        int min, max;
        double low, high;

        Extrema(Index index) { this.index = index; }

        void reset(int i) {
            min = max = i;
            low = high = index.y(i);
        }

        void add(int i) {
            double value = index.y(i);
            if (value < low) { low = value; min = i; }
            if (value > high) { high = value; max = i; }
        }
    }
}
