package dev.plotify.swt;

import dev.plotify.ChartType;
import dev.plotify.Range;
import dev.plotify.SeriesView;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.graphics.Rectangle;

/** Only pixel-bounded geometry is retained between paints. */
final class PlotFrame {
    record Trace(int id, SeriesView view, int[] indices) {}
    final Rectangle area;
    final Range x, y;
    final List<Trace> traces = new ArrayList<>();
    final long visible;
    final int barWidth;

    PlotFrame(List<SeriesView> data, Range x, Rectangle area, ChartType type) {
        this(data, x, area, type, false);
    }

    PlotFrame(List<SeriesView> data, Range x, Rectangle area, ChartType type, boolean playback) {
        this.x = x;
        this.area = area;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        long count = 0;
        int longest = 1;
        for (int id = 0; id < data.size(); id++) {
            if (data.get(id).size() == 0) continue;
            // Hold the Y scale steady while the X window moves over the recording.
            if (playback) {
                Range levels = data.get(id).yBounds();
                min = Math.min(min, levels.min());
                max = Math.max(max, levels.max());
            }
            SeriesView view = data.get(id).window(x);
            if (view.size() == 0) continue;
            count += view.size();
            longest = Math.max(longest, view.size());
            int[] indices = view.sample(x, area.width);
            if (!playback) for (int i : indices) {
                double value = view.y(i);
                min = Math.min(value, min);
                max = Math.max(value, max);
            }
            traces.add(new Trace(id, view, indices));
        }
        visible = count;
        barWidth = Math.max(1, Math.min(42, (int) (0.78 * area.width / longest)) / Math.max(1, traces.size()));
        if (type == ChartType.BAR && count > 0) {
            min = Math.min(0, min);
            max = Math.max(0, max);
            int pad = Math.min(area.width / 3, (barWidth * traces.size() + 1) / 2);
            area.x += pad;
            area.width -= 2 * pad;
        }
        Range bounds = Scale.expand(min, max);
        double padding = bounds.span() * 0.09;
        y = new Range(Math.max(-Double.MAX_VALUE, bounds.min() - padding),
                      Math.min(Double.MAX_VALUE, bounds.max() + padding));
    }

    int px(double value) { return area.x + (int) Math.round(Scale.fraction(value, x) * area.width); }
    int py(double value) { return area.y + area.height - (int) Math.round(Scale.fraction(value, y) * area.height); }
    double xAt(int pixel) {
        double t = Math.max(0, Math.min(1, (pixel - area.x) / (double) area.width));
        return x.at(t);
    }
}
