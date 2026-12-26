package dev.plotify.swt;

import dev.plotify.ChartType;
import dev.plotify.Range;
import dev.plotify.XYSeries;
import java.util.List;
import org.eclipse.swt.graphics.Rectangle;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScaleTest {
    @Test void timeLabelsStayReadableWhenZooming() {
        assertArrayEquals(new String[]{"-60 s", "-30 s", "0 s"}, Scale.timeLabels(60_000, 2));
        assertEquals("-9.812 s", Scale.timeLabels(9811.78236581, 5)[0]);
        assertArrayEquals(new String[]{"-20 ms", "-10 ms", "0 ms"}, Scale.timeLabels(20, 2));
    }

    @Test void zoomRetainsItsAnchorAndCannotPanOutsideFullDomain() {
        Range full = new Range(100, 200);
        Range zoom = Scale.zoom(full, full, 0.25, 0.5);
        assertEquals(new Range(112.5, 162.5), zoom);
        assertEquals(full, Scale.zoom(full, zoom, 0, 2));
        assertEquals(new Range(100, 150), Scale.clamp(full, 0, 50, zoom));
        assertEquals(new Range(150, 200), Scale.clamp(full, 200, 50, zoom));
    }

    @Test void emptyAndSinglePointDataHavePlottableDomains() {
        assertTrue(Scale.domain(List.of()).span() > 0);
        assertTrue(Scale.expand(0, 0).span() > 0);
        assertTrue(Scale.expand(1.7e12, 1.7e12).span() > 0);
    }

    @Test void frameFitsExtremaAndCountsOriginalPoints() {
        var view = XYSeries.regular("a", 0, 1, 0, 50, 20, 2, -15, 5, 100).view();
        var frame = new PlotFrame(List.of(view), new Range(1, 5), new Rectangle(10, 5, 1, 100), ChartType.LINE);
        assertEquals(5, frame.visible);
        assertTrue(frame.y.contains(-15) && frame.y.contains(50) && !frame.y.contains(100));
        assertEquals(10, frame.px(1));
        assertEquals(11, frame.px(5));
        assertEquals(5, frame.xAt(11));
    }
}
