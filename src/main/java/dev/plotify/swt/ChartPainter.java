package dev.plotify.swt;

import dev.plotify.Chart;
import dev.plotify.ChartFilter;
import dev.plotify.ChartType;
import dev.plotify.Range;
import dev.plotify.SeriesView;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Path;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;

/** Renders the cached chart and the lightweight interactive overlay separately. */
final class ChartPainter {
    enum Action { TYPE, FILTER, FIT, SAVE, SERIES }
    record Target(Rectangle box, Action action, int series) {}
    final List<Target> targets = new ArrayList<>();
    private final Theme theme;
    private final Chart chart;
    private final ChartFilter filter;
    private final int width, height;
    private int lineHeight;
    PlotFrame frame;

    ChartPainter(Theme theme, Chart chart, ChartFilter filter, int width, int height) {
        this.theme = theme;
        this.chart = chart;
        this.filter = filter;
        this.width = width;
        this.height = height;
    }

    void draw(GC gc, List<SeriesView> data, Range domain, boolean controls) {
        draw(gc, data, domain, controls, false);
    }

    void draw(GC gc, List<SeriesView> data, Range domain, boolean controls, boolean playback) {
        gc.setBackground(theme.background);
        gc.fillRectangle(0, 0, width, height);
        gc.setFont(theme.base);
        gc.setAntialias(SWT.ON);
        lineHeight = gc.getFontMetrics().getHeight();
        int margin = width < 500 ? 10 : 24;
        int right = width - margin;
        if (controls && theme.style.toolbar() && height >= 200 && width >= 240) {
            if (width >= 580) right = button(gc, right, "", Action.SAVE);
            if (width >= 490) right = button(gc, right, "Fit", Action.FIT);
            right = button(gc, right, "Filters", Action.FILTER);
            if (width >= 660) {
                String type = chart.type().name().toLowerCase(Locale.ROOT);
                right = button(gc, right, Character.toUpperCase(type.charAt(0)) + type.substring(1), Action.TYPE);
            }
        }
        int top = 8;
        if (height >= 200) {
            gc.setFont(theme.title);
            text(gc, shorten(gc, chart.title(), right - margin - 6), margin, 16, theme.ink);
            gc.setFont(theme.base);
            top = lineHeight + 40;
            int x = margin;
            boolean compact = chart.series().size() > 6 && filter.series() != null;
            for (int i = 0; theme.style.legend() && i < chart.series().size(); i++) {
                String name = chart.series().get(i).name();
                if (compact && !filter.includes(name)) continue;
                int w = gc.stringExtent(name).x + 29;
                if (x + w > width - margin - 24) {
                    int remaining = 0;
                    for (int j = i; j < chart.series().size(); j++) {
                        if (!compact || filter.includes(chart.series().get(j).name())) remaining++;
                    }
                    text(gc, "+" + remaining, x, top, theme.muted);
                    break;
                }
                boolean on = filter.includes(name);
                Color color = on ? theme.line(i, name) : theme.border;
                int cy = top + lineHeight / 2;
                gc.setBackground(color);
                gc.fillRoundRectangle(x, cy - 2, 20, 4, 4, 4);
                gc.fillOval(x + 6, cy - 4, 8, 8);
                text(gc, name, x + 27, top, on ? theme.ink : theme.muted);
                if (controls) targets.add(new Target(new Rectangle(x, top - 4, w, lineHeight + 8), Action.SERIES, i));
                x += w + 19;
            }
            if (theme.style.legend()) top += lineHeight + 15;
        }
        if (!chart.yLabel().isBlank() && height >= 290) {
            text(gc, chart.yLabel(), margin, top, theme.muted);
            top += lineHeight + 10;
        }
        int bottom = height - (lineHeight + 18);
        boolean footer = controls && theme.style.footer() && height >= 320;
        if (footer) bottom -= lineHeight + 32;
        boolean xLabel = height >= 265 && !chart.xLabel().isBlank();
        if (xLabel) bottom -= lineHeight + 10;
        int left = margin + gc.stringExtent("0,000.0").x + 9;
        int plotWidth = width - left - margin - 25;
        if (plotWidth < 20 || bottom - top < 20) return;
        frame = new PlotFrame(data, domain, new Rectangle(left, top, plotWidth, bottom - top), chart.type(), playback);
        if (frame.visible == 0) {
            String message = "No matching data";
            text(gc, message, left + (plotWidth - gc.stringExtent(message).x) / 2,
                    (top + bottom - lineHeight) / 2, theme.muted);
        } else {
            axes(gc, playback);
            for (int i = 0; i < frame.traces.size(); i++) {
                drawTrace(gc, frame.traces.get(i), i);
            }
        }
        if (xLabel) {
            String label = chart.xLabel();
            text(gc, label, left + (plotWidth - gc.stringExtent(label).x) / 2, bottom + lineHeight + 14, theme.muted);
        }
        if (footer) {
            gc.setForeground(theme.grid);
            gc.drawLine(margin, height - lineHeight - 23, width - margin, height - lineHeight - 23);
            int y = height - lineHeight - 11;
            long total = chart.series().stream().mapToLong(s -> s.size()).sum();
            String count = String.format(Locale.US, "%,d of %,d points", frame.visible, total);
            text(gc, count, margin, y, theme.muted);
            String help = "Scroll to zoom     ·     Drag to select     ·     Shift + drag to pan";
            int helpX = width - margin - gc.stringExtent(help).x;
            if (helpX > margin + gc.stringExtent(count).x + 15) text(gc, help, helpX, y, theme.muted);
        }
    }

    private int button(GC gc, int right, String caption, Action action) {
        boolean active = action == Action.FILTER && !filter.equals(ChartFilter.all());
        int w = caption.isEmpty() ? 36 : gc.stringExtent(caption).x + 46;
        int h = lineHeight + 16;
        int left = right - w, cy = 13 + h / 2, cx = left + 18;
        gc.setBackground(active ? theme.tint : theme.background);
        gc.setForeground(active ? theme.accent : theme.border);
        gc.fillRoundRectangle(left, 13, w, h, 11, 11);
        gc.drawRoundRectangle(left, 13, w, h, 11, 11);
        Color color = active ? theme.accent : theme.ink;
        text(gc, caption, left + (action == Action.TYPE ? 14 : 32), cy - lineHeight / 2, color);
        gc.setLineWidth(2);
        gc.setLineCap(SWT.CAP_ROUND);
        switch (action) {
            case TYPE -> gc.drawPolyline(new int[]{right-21,cy-2, right-17,cy+2, right-13,cy-2});
            case FILTER -> {
                gc.drawLine(cx-7, cy-4, cx+7, cy-4);
                gc.drawLine(cx-7, cy+4, cx+7, cy+4);
                gc.setBackground(theme.background);
                gc.fillOval(cx-5, cy-6, 4, 4);
                gc.fillOval(cx+1, cy+2, 4, 4);
                gc.drawOval(cx-5, cy-6, 4, 4);
                gc.drawOval(cx+1, cy+2, 4, 4);
            }
            case FIT -> {
                for (int dx : new int[]{-1, 1}) for (int dy : new int[]{-1, 1}) {
                    gc.drawPolyline(new int[]{cx+dx*3,cy+dy*6, cx+dx*6,cy+dy*6, cx+dx*6,cy+dy*3});
                }
            }
            case SAVE -> {
                gc.drawLine(cx, cy-7, cx, cy+2);
                gc.drawPolyline(new int[]{cx-4,cy-1, cx,cy+3, cx+4,cy-1});
                gc.drawPolyline(new int[]{cx-7,cy+4, cx-7,cy+7, cx+7,cy+7, cx+7,cy+4});
            }
            default -> throw new IllegalStateException();
        }
        gc.setLineWidth(1);
        targets.add(new Target(new Rectangle(left, 13, w, h), action, -1));
        return left - 8;
    }

    private void axes(GC gc, boolean playback) {
        Rectangle area = frame.area;
        int bottom = area.y + area.height;
        double step = Scale.step(frame.y, area.height / (lineHeight + 23));
        DecimalFormat numbers = Scale.format(step, frame.y);
        double first = Math.ceil(frame.y.min() / step) * step;
        int labelWidth = Math.max(gc.stringExtent(numbers.format(frame.y.min())).x,
                gc.stringExtent(numbers.format(frame.y.max())).x);
        int extra = Math.min(area.width / 3, Math.max(0, labelWidth + 18 - area.x));
        area.x += extra;
        area.width -= extra;
        gc.setAntialias(SWT.OFF);
        for (int i = 0; i < 128; i++) {
            double value = first + i * step;
            if (!Double.isFinite(value) || value > frame.y.max()) break;
            int py = frame.py(value);
            String label = numbers.format(Math.abs(value) < step / 1e6 ? 0 : value);
            int x = area.x - 12 - gc.stringExtent(label).x;
            text(gc, label, Math.max(0, x), py - lineHeight / 2, theme.muted);
            gc.setForeground(theme.grid);
            gc.drawLine(area.x, py, area.x + area.width, py);
        }
        gc.setForeground(theme.border);
        gc.drawLine(area.x, bottom, area.x + area.width, bottom);
        boolean custom = chart.xFormatter() != null;
        int ticks = Math.max(1, area.width / (custom ? 80 : 92));
        double xStep = Scale.step(frame.x, ticks);
        double start = Math.ceil(frame.x.min() / xStep) * xStep;
        DecimalFormat xFormat = Scale.format(xStep, frame.x);
        int previous = -10;
        for (int i = 0; i <= ticks; i++) {
            // Format the actual tick value. Converting a rounded screen position
            // back to a timestamp can shift a time label by a minute or more.
            double value = custom && !playback ? frame.x.at((double) i / ticks) : start + i * xStep;
            if (!Double.isFinite(value) || value > frame.x.max()) break;
            int px = frame.px(value);
            String label = custom ? chart.xFormatter().apply(value) : xFormat.format(value);
            int w = gc.stringExtent(label).x;
            int tx = Math.min(px - w / 2, width - w - 5);
            if (tx <= previous + 8) continue;
            text(gc, label, tx, bottom + 8, theme.muted);
            previous = tx + w;
        }
        gc.setAntialias(SWT.ON);
    }

    private void drawTrace(GC gc, PlotFrame.Trace trace, int order) {
        SeriesView view = trace.view();
        int[] indices = trace.indices();
        Color color = theme.line(trace.id(), trace.view().source().name());
        gc.setBackground(color);
        gc.setForeground(color);
        if (chart.type() == ChartType.BAR || chart.type() == ChartType.SCATTER) {
            drawMarkers(gc, trace, order);
            return;
        }
        int[] points = new int[2 * indices.length];
        int n = 0;
        long travel = 0;
        for (int j = 0; j < indices.length; j++) {
            int i = indices[j];
            if (j > 0 && !view.connected(indices[j - 1], i)) {
                stroke(gc, points, n, travel);
                n = 0;
                travel = 0;
            }
            int x = frame.px(view.x(i)), y = frame.py(view.y(i));
            if (n > 0) {
                if (x == points[n-2] && y == points[n-1]) continue;
                travel += Math.abs(y - points[n-1]);
            }
            points[n++] = x;
            points[n++] = y;
        }
        stroke(gc, points, n, travel);
    }

    private void stroke(GC gc, int[] buffer, int n, long travel) {
        if (n == 2) {
            if (buffer.length > 2 * frame.area.width) gc.fillRectangle(buffer[0] - 1, buffer[1] - 1, 2, 2);
            else gc.fillOval(buffer[0] - 2, buffer[1] - 2, 4, 4);
            return;
        }
        boolean dense = travel > frame.area.width * 12L;
        gc.setAntialias(dense ? SWT.OFF : SWT.ON);
        if (chart.type() == ChartType.AREA) {
            int[] poly = Arrays.copyOf(buffer, n + 4);
            poly[n] = buffer[n - 2];
            poly[n + 2] = buffer[0];
            poly[n + 1] = poly[n + 3] = frame.area.y + frame.area.height;
            gc.setAlpha(38);
            gc.fillPolygon(poly);
            gc.setAlpha(255);
        }
        gc.setLineWidth(theme.style.lineWidth() == 0 ? (dense ? 1 : 2) : theme.style.lineWidth());
        gc.setLineJoin(SWT.JOIN_ROUND);
        gc.drawPolyline(n == buffer.length ? buffer : Arrays.copyOf(buffer, n));
        gc.setLineWidth(1);
        gc.setAntialias(SWT.ON);
    }

    private void drawMarkers(GC gc, PlotFrame.Trace trace, int order) {
        SeriesView view = trace.view();
        boolean bars = chart.type() == ChartType.BAR;
        int zero = bars ? frame.py(0) : 0;
        int width = frame.barWidth;
        int offset = width * order - frame.traces.size() * width / 2;
        boolean dense = trace.indices().length > frame.area.width;
        gc.setAntialias(dense || bars ? SWT.OFF : SWT.ON);
        gc.setAlpha(dense ? 160 : 215);
        Path path = new Path(gc.getDevice());
        try {
            for (int i : trace.indices()) {
                int px = frame.px(view.x(i)), py = frame.py(view.y(i));
                if (bars) {
                    path.addRectangle(px + offset, Math.min(py, zero), width, Math.max(1, Math.abs(py - zero)));
                } else if (dense) {
                    path.addRectangle(px - 1, py - 1, 2, 2);
                } else {
                    path.addArc(px - 3, py - 3, 6, 6, 0, 360);
                    path.close();
                }
            }
            gc.setFillRule(SWT.FILL_WINDING);
            gc.fillPath(path);
        } finally {
            path.dispose();
            gc.setAlpha(255);
            gc.setAntialias(SWT.ON);
        }
    }

    void hover(GC gc, Point cursor) {
        if (frame == null || !frame.area.contains(cursor) || frame.visible == 0) return;
        Rectangle r = frame.area;
        double x = frame.xAt(cursor.x);
        gc.setFont(theme.base);
        gc.setForeground(theme.muted);
        gc.setLineStyle(SWT.LINE_DASH);
        gc.drawLine(cursor.x, r.y, cursor.x, r.y + r.height);
        gc.setLineStyle(SWT.LINE_SOLID);
        int maxRows = Math.max(1, (r.height - 42) / (lineHeight + 6));
        int rows = Math.min(frame.traces.size(), maxRows);
        int h = 22 + (rows + 1) * (lineHeight + 6);
        String caption = chart.xFormatter() == null ? cursorNumber(x) : chart.xFormatter().apply(x);
        String[] lines = new String[rows];
        int w = gc.stringExtent(caption).x + 26;
        for (int j = 0; j < rows; j++) {
            PlotFrame.Trace trace = frame.traces.get(j);
            SeriesView v = trace.view();
            int i = v.nearest(x);
            int px = frame.px(v.x(i)), py = frame.py(v.y(i));
            gc.setBackground(theme.line(trace.id(), trace.view().source().name()));
            gc.fillOval(px - 4, py - 4, 8, 8);
            lines[j] = v.source().name() + "    " + cursorNumber(v.y(i));
            w = Math.max(w, gc.stringExtent(lines[j]).x + 42);
        }
        int left = cursor.x + w + 16 < width ? cursor.x + 14 : Math.max(0, cursor.x - w - 14);
        int top = Math.max(r.y, Math.min(cursor.y - h / 2, r.y + r.height - h));
        gc.setBackground(theme.background);
        gc.setForeground(theme.border);
        gc.fillRoundRectangle(left, top, w, h, 12, 12);
        gc.drawRoundRectangle(left, top, w, h, 12, 12);
        text(gc, caption, left + 12, top + 11, theme.muted);
        for (int j = 0; j < rows; j++) {
            int ty = top + 11 + (j + 1) * (lineHeight + 6);
            gc.setBackground(theme.line(frame.traces.get(j).id(), frame.traces.get(j).view().source().name()));
            gc.fillOval(left + 12, ty + lineHeight / 2 - 4, 8, 8);
            text(gc, lines[j], left + 27, ty, theme.ink);
        }
    }

    private final DecimalFormat cursorFormat = Scale.format(0.0001, new Range(0, 1));
    private String cursorNumber(double n) {
        return Math.abs(n) > 1e10 || (n != 0 && Math.abs(n) < 0.0001) ? Double.toString(n) : cursorFormat.format(n);
    }

    private static String shorten(GC gc, String text, int width) {
        if (width <= 0) return "";
        if (gc.stringExtent(text).x <= width) return text;
        int lo = 0, hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (gc.stringExtent(text.substring(0, mid) + "…").x <= width) lo = mid;
            else hi = mid - 1;
        }
        return text.substring(0, lo) + "…";
    }

    static void text(GC gc, String value, int x, int y, Color color) {
        gc.setForeground(color);
        gc.drawString(value, x, y, true);
    }
}
