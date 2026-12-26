package dev.plotify;

import static org.junit.jupiter.api.Assertions.*;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class SeriesViewTest {
    @Test void seriesValidatesInputAndOwnsItsValues() {
        double[] x = {-1, 0, 0, 3};
        double[] y = {5, 6, 8, 2};
        XYSeries s = XYSeries.of("a", x, y);
        x[0] = 9;
        y[1] = 0;
        assertEquals(-1, s.x(0));
        assertEquals(6, s.y(1));
        assertThrows(IllegalArgumentException.class, () -> XYSeries.of("x", x, y));
        assertThrows(IllegalArgumentException.class, () -> XYSeries.of("x", new double[]{0}, y));
        assertThrows(IllegalArgumentException.class, () -> XYSeries.of("x", new double[]{Double.NaN}, new double[]{0}));
        assertThrows(IllegalArgumentException.class, () -> XYSeries.regular("x", 1, 0, y));
        assertThrows(IllegalArgumentException.class, () -> XYSeries.regular("x", 1, 1, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Range(5, 0));
        assertThrows(IllegalArgumentException.class, () -> new Range(Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> ChartFactory.createXYLineChart("a", "", "", s, s));
    }

    @Test void filtersAreInclusiveAndPreserveRowsAndGaps() {
        XYSeries s = XYSeries.of("x", new double[]{-5, 2, 2, 3, 5, 6, 7, 8},
                new double[]{-1, 0, 1, Double.NaN, 5, 6, 7, 8});
        var original = s.view();
        assertEquals(7, original.size());
        assertFalse(original.connected(1, 4));
        assertEquals(2, original.window(new Range(2, 2)).size());
        var filter = ChartFilter.all().withXRange(2, 7).withYRange(0, 7)
                .where((series, i) -> i != 5).where((series, i) -> series.y(i) != 5);
        var result = filter.apply(s);
        assertEquals(3, result.size());
        assertEquals(1, result.sourceIndex(0));
        assertEquals(2, result.sourceIndex(1));
        assertEquals(6, result.sourceIndex(2));
        assertTrue(result.connected(0, 1));
        assertFalse(result.connected(1, 2));
        assertEquals(0, result.nearest(2));
        assertEquals(2, result.nearest(6.5));
        assertEquals(2, result.nearest(99));
        assertEquals(0, result.nearest(-100));
        assertEquals(7, s.view().size());
        assertThrows(IndexOutOfBoundsException.class, () -> result.y(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> result.x(3));
    }

    @Test void emptyAndDegenerateDomainsAreSupported() {
        for (var v : new SeriesView[]{XYSeries.regular("x", 0, 1).view(),
                XYSeries.regular("x", 0, 1, Double.NaN).view(),
                ChartFilter.all().withSeries().apply(XYSeries.regular("x", 0, 1, 2))}) {
            assertEquals(0, v.size());
            assertEquals(-1, v.nearest(0));
            assertEquals(0, v.sample(new Range(0, 1), 32).length);
        }
        var view = XYSeries.of("flat", new double[6], new double[]{1, 2, 10, -5, 0, 2}).view();
        assertArrayEquals(new int[]{0, 2, 3, 5}, view.sample(new Range(0, 0), 1));
        assertThrows(IllegalArgumentException.class, () -> view.sample(new Range(0, 0), 0));
    }

    @Test void seriesSelectionAndTimeFormatting() {
        var a = XYSeries.regular("A", 0, 1000, 0, 4, 6);
        var b = XYSeries.regular("B", 0, 1000, 2, 1, 3);
        Chart chart = ChartFactory.createTimeSeriesChart("time", "t", "amp",
                DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC), a, b);
        assertEquals("00:00:02", chart.xFormatter().apply(b.x(2)));
        Set<String> names = new HashSet<>(Set.of("A"));
        ChartFilter filter = new ChartFilter(names, null, null, null);
        names.clear();
        var views = chart.filter(filter);
        assertSame(a.view(), views.get(0));
        assertEquals(0, views.get(1).size());
        assertEquals(ChartType.BAR, chart.withType(ChartType.BAR).type());
    }

    @Test void contiguousAndPagedSelectionsHaveExactSourceIndices() {
        double[] y = new double[32769];
        Arrays.setAll(y, i -> i);
        XYSeries s = XYSeries.regular("a", 0, 1, y);
        var contiguous = ChartFilter.all().withXRange(10, 30000).withYRange(21, 10020).apply(s);
        assertEquals(10_000, contiguous.size());
        assertEquals(21, contiguous.sourceIndex(0));
        assertEquals(10020, contiguous.sourceIndex(9999));
        var paged = ChartFilter.all().withXRange(10, 30000)
                .where((series, i) -> i < 13000 || i % 2 == 0).apply(s);
        int j = 0;
        for (int i = 10; i <= 30000; i++) {
            if (i < 13000 || i % 2 == 0) assertEquals(i, paged.sourceIndex(j++));
        }
        assertEquals(j, paged.size());
    }

    @Test void millionPointPeakSurvivesReduction() {
        double[] values = new double[1_000_000];
        values[611123] = 70;
        values[611131] = -15;
        var view = XYSeries.regular("test", 0, 1, values).view();
        int[] sample = view.sample(new Range(0, values.length - 1), 800);
        assertTrue(sample.length <= 3200);
        assertTrue(Arrays.binarySearch(sample, 611123) >= 0);
        assertTrue(Arrays.binarySearch(sample, 611131) >= 0);
        assertEquals(1_000_000, view.size());
    }

    @Test void compareTreeAgainstBruteForceOnIrregularFilteredWindows() {
        Random random = new Random(932147);
        double[] xs = new double[30007], ys = new double[xs.length];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = (i == 0 ? 0 : xs[i - 1]) + random.nextInt(5);
            ys[i] = random.nextDouble() < 0.02 ? Double.NaN : random.nextDouble();
        }
        XYSeries source = XYSeries.of("x", xs, ys);
        var filtered = ChartFilter.all().withYRange(0.1, 0.9).where((s, i) -> i % 7 != 2).apply(source);
        for (int k = 0; k < 60; k++) {
            Range window = new Range(random.nextInt(17000), 37000 + random.nextInt(21000));
            SeriesView v = (k % 2 == 0 ? filtered : source.view()).window(window);
            Range domain = new Range(window.min() + 38, window.max() - 504);
            int width = random.nextInt(1, 200);
            int[] actual = v.sample(domain, width);
            assertTrue(actual.length <= 4 * width);
            var expected = new ArrayList<Integer>();
            int pos = 0;
            while (pos < v.size() && v.x(pos) < domain.min()) pos++;
            for (int col = 1; col <= width; col++) {
                int first = pos, low = pos, high = pos;
                double boundary = domain.min() + domain.span() * ((double) col / width);
                while (pos < v.size() && (col == width ? v.x(pos) <= domain.max() : v.x(pos) < boundary)) {
                    if (v.y(pos) < v.y(low)) low = pos;
                    if (v.y(pos) > v.y(high)) high = pos;
                    pos++;
                }
                if (pos > first) expected.addAll(new TreeSet<>(Arrays.asList(first, low, high, pos - 1)));
            }
            assertArrayEquals(expected.stream().mapToInt(i -> i).toArray(), actual);
        }
    }

    @Test void generatedLargeSeriesKeepsTheSameExtremaAtEveryZoomLevel() {
        var series = XYSeries.generate("large", 0, 1, 7_000_000, i ->
                i == 3_499_999 ? -99 : i == 3_500_001 ? 111 : 0);
        int[] buffer = new int[4 * 1280];
        for (double width = 3_500_000; width > 1; width *= .7) {
            var window = new Range(3_500_000 - width, 3_500_000 + width);
            var view = series.view().window(window);
            assertEquals(new Range(-99, 111), view.yBounds());
            int count = view.sampleInto(window, 1280, buffer);
            assertTrue(count <= 5120);
            assertTrue(Arrays.binarySearch(buffer, 0, count, 3_499_999 - view.sourceIndex(0)) >= 0);
            assertTrue(Arrays.binarySearch(buffer, 0, count, 3_500_001 - view.sourceIndex(0)) >= 0);
        }
    }

    @Test void regularLookupHandlesLargeEpochAndDuplicateTimestamps() {
        var values = XYSeries.generate("time", 1.7e12, .0001, 1000, i -> i);
        for (int i = 0; i < values.size(); i++) {
            double x = values.x(i);
            var same = values.view().window(new Range(x, x));
            assertTrue(same.size() > 0);
            assertEquals(x, same.x(0));
            assertEquals(x, same.x(same.size() - 1));
            int first = same.sourceIndex(0);
            assertTrue(first == 0 || values.x(first - 1) < x);
            assertTrue(first + same.size() == values.size() || values.x(first + same.size()) > x);
        }
    }
}
