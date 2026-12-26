package dev.plotify.swt;

import dev.plotify.Range;
import dev.plotify.SeriesView;
import java.util.Locale;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Rectangle;

/** One indexed overview of the focused channel (or first selected channel). */
final class GridNavigator {
    private static final int HEIGHT = 54, GRIP = 5, MIN_WINDOW = 20;
    private Rectangle track;
    private SeriesView source;
    private GridWorker.Trace preview;
    private boolean visible = true;

    void reset() {
        track = null;
        source = null;
        preview = null;
    }

    boolean visible() { return visible; }
    void visible(boolean visible) {
        this.visible = visible;
        reset();
    }

    int layout(GC gc, Rectangle area, Theme theme, SeriesView view, int index, Range domain,
               GridWorker worker, Runnable refresh) {
        if (!visible || area.width < 260 || area.height < 210 || view == null) {
            reset();
            return area.height;
        }
        int top = area.height - HEIGHT;
        int left = area.width < 500 ? 10 : 108;
        int right = area.width < 500 ? 10 : 104;
        Rectangle next = new Rectangle(left, top + 8, area.width - left - right, HEIGHT - 16);
        if (!next.equals(track) || source != view) {
            track = next;
            source = view;
            preview = null;
            Range y = view.yBounds();
            if (y != null) {
                var projection = new GridWorker.Projection(view, Scale.expand(y.min(), y.max()),
                        next.x + 1, next.y + 3, next.width - 2, next.height - 6);
                worker.overview(projection, domain, result -> {
                    if (track != next) return;
                    preview = result;
                    refresh.run();
                });
            }
        }
        gc.setFont(theme.base);
        gc.setForeground(theme.border);
        gc.drawLine(0, top, area.width, top);
        gc.drawRectangle(track);
        if (area.width >= 500) {
            String name = view.source().name();
            gc.setFont(theme.emphasis);
            ChartPainter.text(gc, "Overview", 12, top + 8, theme.ink);
            gc.setFont(theme.base);
            if (gc.stringExtent(name).x > left - 18) name = "Plot " + (index + 1);
            ChartPainter.text(gc, name, 12, top + 27, theme.muted);
            long seconds = Math.round(domain.span() / 1000);
            String duration = seconds == 0 ? Math.round(domain.span()) + " ms" :
                    String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
            int x = area.width - right + 14;
            ChartPainter.text(gc, "Duration", x, top + 8, theme.muted);
            ChartPainter.text(gc, duration, x, top + 27, theme.ink);
        }
        if (preview != null) {
            gc.setAntialias(SWT.OFF);
            gc.setLineWidth(1);
            gc.setForeground(theme.line(index, view.source().name()));
            for (int[] points : preview.lines()) {
                if (points.length == 2) gc.drawPoint(points[0], points[1]);
                else gc.drawPolyline(points);
            }
        }
        return top;
    }

    boolean contains(int x, int y) {
        return track != null && x >= track.x - GRIP && x <= track.x + track.width + GRIP
                && y >= track.y && y <= track.y + track.height;
    }

    private Rectangle thumb(Range time, Range domain) {
        int start = pixel(time.min(), domain), end = pixel(time.max(), domain);
        // Keep both handles and the center draggable even when a window is narrower than one pixel.
        int width = Math.max(MIN_WINDOW, end - start);
        int x = Math.max(0, Math.min(track.width - width, (start + end - width) / 2));
        return new Rectangle(track.x + x, track.y, width, track.height);
    }

    private int pixel(double value, Range domain) {
        return (int) Math.round(track.width * Math.max(0, Math.min(1, Scale.fraction(value, domain))));
    }

    GridNavigation.Mode hit(int x, Range time, Range domain) {
        Rectangle r = thumb(time, domain);
        if (Math.abs(x - r.x) <= GRIP) return GridNavigation.Mode.LEFT;
        if (Math.abs(x - r.x - r.width) <= GRIP) return GridNavigation.Mode.RIGHT;
        if (x > r.x && x < r.x + r.width) return GridNavigation.Mode.MOVE;
        return GridNavigation.Mode.CENTER;
    }

    Range drag(GridNavigation.Mode mode, Range domain, Range time, int start, int x) {
        if (track == null) return time;
        double delta = (x - start) * domain.span() / track.width;
        double left = Math.max(domain.min(), Math.min(domain.max(), time.min()));
        double right = Math.max(domain.min(), Math.min(domain.max(), time.max()));
        if (mode == GridNavigation.Mode.LEFT || mode == GridNavigation.Mode.RIGHT) {
            double minWidth = Math.min(time.span(), domain.span() / track.width);
            if (mode == GridNavigation.Mode.LEFT) {
                left = Math.max(domain.min(), Math.min(right - minWidth, left + delta));
            } else {
                right = Math.min(domain.max(), Math.max(left + minWidth, right + delta));
            }
            return left < right ? new Range(left, right) : time;
        }
        double width = Math.min(domain.span(), time.span());
        double origin = mode == GridNavigation.Mode.MOVE ? time.min() + delta
                : domain.at((x - track.x) / (double) track.width) - width * .5;
        return Scale.clamp(domain, origin, width, time);
    }

    void draw(GridNavigation.Overlay overlay, Theme theme, Range window, Range domain) {
        if (track == null) return;
        Rectangle r = thumb(window, domain);
        int end = r.x + r.width;
        if (r.x > track.x) overlay.fill(track.x, r.y, r.x - track.x, r.height, theme.background, 145);
        if (end < track.x + track.width) overlay.fill(end, r.y, track.x + track.width - end, r.height, theme.background, 145);
        overlay.highlight(r, theme.accent, 3);
        for (int x : new int[]{r.x, end - 3}) {
            overlay.fill(x - 2, r.y + r.height / 2 - 8, 7, 16, theme.accent, 255);
            overlay.fill(x + 1, r.y + r.height / 2 - 5, 1, 10, theme.background, 230);
        }
    }
}
