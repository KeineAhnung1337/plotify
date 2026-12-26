package dev.plotify.swt;

import dev.plotify.Range;
import dev.plotify.SeriesView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Event;

/** Display-thread navigation shared by the SWT and OpenGL grid surfaces. */
final class GridNavigation {
    private static final int HISTORY = 64, THRESHOLD = 4;
    private static final double STEP = .72;
    private final TimeSeriesGrid grid;
    final GridNavigator navigator = new GridNavigator();
    final List<Pane> panes = new ArrayList<>();
    private final Deque<View> back = new ArrayDeque<>(), forward = new ArrayDeque<>();
    private Map<Integer, Range> manual = Map.of();
    private Range[] fullY = new Range[0];
    Range domain = new Range(0, 1);
    Range window = new Range(0, 10_000);
    private Gesture gesture;
    boolean timeOnly, reverseDragResetsZoom;
    private boolean[] scaled = new boolean[0];
    private Rectangle selection;

    private record View(Range time, Map<Integer, Range> levels) {}
    record Pane(int index, Rectangle box, Rectangle area) {}
    enum Mode { SELECT, PAN, MOVE, LEFT, RIGHT, CENTER }

    private static final class Gesture {
        final Mode mode;
        final Pane pane;
        final int x, y, button;
        View start;
        boolean moved, reset;
        Gesture(Mode mode, Pane pane, Event e) {
            this.mode = mode;
            this.pane = pane;
            x = e.x;
            y = e.y;
            button = e.button;
        }
    }

    GridNavigation(TimeSeriesGrid grid) {
        this.grid = grid;
        grid.addListener(SWT.MouseWheel, this::wheel);
        grid.addListener(SWT.MouseHorizontalWheel, e -> {
            if ((e.stateMask & SWT.SHIFT) != 0) wheel(e);
        });
        grid.addListener(SWT.MouseDown, this::down);
        grid.addListener(SWT.MouseUp, this::up);
        grid.addListener(SWT.MouseMove, this::move);
        grid.addListener(SWT.MouseDoubleClick, e -> {
            if (e.button != 1) return;
            cancel();
            for (Pane p : panes) if (p.box.contains(e.x, e.y)) {
                grid.focusPlot(grid.getFocusedPlot() < 0 ? p.index : -1);
                break;
            }
        });
        grid.addListener(SWT.KeyDown, e -> {
            if ((e.stateMask & SWT.ALT) != 0 && (e.keyCode == SWT.ARROW_LEFT || e.keyCode == SWT.ARROW_RIGHT)) {
                history(e.keyCode == SWT.ARROW_LEFT);
                e.doit = false;
            } else if (e.character == SWT.ESC || e.keyCode == SWT.ESC) {
                if (gesture != null) cancel();
                else if (grid.getFocusedPlot() >= 0) grid.focusPlot(-1);
            } else if (e.character == '0') fit();
            else if (e.character == '+' || e.character == '=') zoom(.5, STEP);
            else if (e.character == '-') zoom(.5, 1 / STEP);
        });
    }

    void reset(List<SeriesView> views) {
        clearHistory();
        panes.clear();
        domain = Scale.domain(views);
        manual = Map.of();
        fullY = new Range[views.size()];
        scaled = new boolean[views.size()];
        for (int i = 0; i < fullY.length; i++) fullY[i] = Scale.gridLevels(views.get(i).yBounds());
        navigator.reset();
    }

    /** Grow limits only when data would leave the plot. Never rescale on a time zoom. */
    boolean updateLive(List<SeriesView> views) {
        domain = Scale.domain(views);
        boolean changed = false;
        for (int i = 0; i < fullY.length; i++) {
            Range b = views.get(i).yBounds();
            if (b == null) continue;
            Range last = fullY[i];
            if (scaled[i] && last.min() <= b.min() && last.max() >= b.max()) continue;
            double low = scaled[i] ? Math.min(last.min(), b.min()) : b.min();
            double high = scaled[i] ? Math.max(last.max(), b.max()) : b.max();
            double padding = Math.max((high - low) * .15, Math.max(Math.abs(low), Math.abs(high)) * .05);
            if (!Double.isFinite(padding)) padding = 0;
            Range next = Scale.gridLevels(new Range(
                    low == b.min() ? Math.max(-Double.MAX_VALUE, low - padding) : low,
                    high == b.max() ? Math.min(Double.MAX_VALUE, high + padding) : high));
            fullY[i] = next;
            scaled[i] = true;
            changed |= !next.equals(last);
        }
        return changed;
    }

    void timeOnly(boolean enabled) {
        if (timeOnly == enabled) return;
        clearHistory();
        timeOnly = enabled;
        if (enabled) manual = Map.of();
    }

    void clearHistory() {
        cancel();
        back.clear();
        forward.clear();
    }

    void cancel() {
        gesture = null;
        if (selection != null) {
            selection = null;
            grid.requestPaint();
        }
    }

    Range levels(int i) { return manual.getOrDefault(i, fullY[i]); }

    private View snapshot() { return new View(window, manual); }

    private static void push(Deque<View> stack, View view) {
        if (stack.size() == HISTORY) stack.removeFirst();
        stack.addLast(view);
    }

    boolean hasHistory(boolean previous) { return !(previous ? back : forward).isEmpty(); }

    void history(boolean previous) {
        cancel();
        Deque<View> from = previous ? back : forward;
        if (from.isEmpty()) return;
        push(previous ? forward : back, snapshot());
        apply(from.removeLast());
    }

    private void apply(View view) {
        boolean labels = window.span() != view.time.span() || !manual.equals(view.levels);
        window = view.time;
        manual = view.levels;
        grid.navigated(labels);
    }

    private void change(View next) {
        if (next.time.equals(window) && next.levels.equals(manual)) return;
        if (gesture == null || !gesture.moved) {
            push(back, snapshot());
            forward.clear();
            if (gesture != null) gesture.moved = true;
        }
        apply(next);
    }

    private View withLevels(Range time, int i, Range y) {
        if (levels(i).equals(y)) return new View(time, manual);
        var next = new HashMap<>(manual);
        if (fullY[i].equals(y)) next.remove(i);
        else next.put(i, y);
        return new View(time, Map.copyOf(next));
    }

    void fit() {
        cancel();
        if (fullY.length > 0) change(new View(domain, Map.of()));
    }

    void zoom(double fraction, double factor) {
        validate(fraction, factor);
        if (fullY.length > 0) change(new View(Scale.zoom(domain, window, fraction, factor), manual));
    }

    void zoomY(int index, double fraction, double factor) {
        validate(fraction, factor);
        if (!timeOnly) change(withLevels(window, index, Scale.zoom(fullY[index], levels(index), fraction, factor)));
    }

    private static void validate(double fraction, double factor) {
        if (!(fraction >= 0 && fraction <= 1 && factor > 0 && Double.isFinite(factor))) {
            throw new IllegalArgumentException("Expected a fraction in [0,1] and a positive zoom factor");
        }
    }

    private static double fraction(int offset, int width) {
        return Math.max(0, Math.min(1, offset / (double) width));
    }

    private void wheel(Event e) {
        if (gesture != null || e.count == 0) return;
        double factor = e.count > 0 ? STEP : 1 / STEP;
        for (Pane p : panes) if (p.box.contains(e.x, e.y)) {
            if (!grid.isFocusControl()) grid.setFocus();
            boolean both = !timeOnly && (e.stateMask & SWT.SHIFT) != 0;
            boolean vertical = !timeOnly && (e.stateMask & SWT.CTRL) != 0;
            double x = fraction(e.x - p.area.x, p.area.width);
            double y = 1 - fraction(e.y - p.area.y, p.area.height);
            Range time = both || !vertical ? Scale.zoom(domain, window, x, factor) : window;
            change(both || vertical
                    ? withLevels(time, p.index, Scale.zoom(fullY[p.index], levels(p.index), y, factor))
                    : new View(time, manual));
            e.doit = false;
            return;
        }
    }

    private void down(Event e) {
        cancel();
        grid.setFocus();
        if (e.button == 2) {
            fit();
        } else if (e.button == 1 && navigator.contains(e.x, e.y)) {
            gesture = new Gesture(navigator.hit(e.x, window, domain), null, e);
            if (gesture.mode == Mode.CENTER) drag(e);
        } else if (e.button == 1 || e.button == 3) {
            for (Pane p : panes) if (p.area.contains(e.x, e.y)) {
                gesture = new Gesture(e.button == 1 ? Mode.SELECT : Mode.PAN, p, e);
                return;
            }
        }
    }

    private void move(Event e) {
        if (gesture == null) {
            int cursor = SWT.CURSOR_ARROW;
            if (navigator.contains(e.x, e.y)) {
                cursor = switch (navigator.hit(e.x, window, domain)) {
                    case LEFT, RIGHT -> SWT.CURSOR_SIZEWE;
                    case MOVE -> SWT.CURSOR_SIZEALL;
                    default -> SWT.CURSOR_HAND;
                };
            } else {
                for (Pane p : panes) if (p.area.contains(e.x, e.y)) {
                    cursor = SWT.CURSOR_CROSS;
                    break;
                }
            }
            var next = grid.getDisplay().getSystemCursor(cursor);
            if (grid.getCursor() != next) grid.setCursor(next);
            return;
        }
        int button = gesture.button == 1 ? SWT.BUTTON1 : SWT.BUTTON3;
        if ((e.stateMask & button) == 0) cancel();
        else drag(e);
    }

    private void up(Event e) {
        Gesture g = gesture;
        if (g == null || e.button != g.button) return;
        drag(e);
        if (g.reset) {
            fit();
            return;
        }
        if (selection != null && g.start != null) {
            int i = g.pane.index;
            Rectangle area = g.pane.area;
            Range t = g.start.time;
            Range y = levels(i);
            Range time = slice(t, fraction(selection.x - area.x, area.width),
                    fraction(selection.x + selection.width - area.x, area.width));
            Range values = slice(y, 1 - fraction(selection.y + selection.height - area.y, area.height),
                    1 - fraction(selection.y - area.y, area.height));
            change(withLevels(time, i, values));
        }
        cancel();
    }

    private static Range slice(Range r, double start, double end) {
        double left = r.at(start), right = r.at(end);
        return left < right ? new Range(left, right) : r;
    }

    private void drag(Event e) {
        Gesture g = gesture;
        if (g.start == null) {
            if (g.mode != Mode.CENTER && Math.max(Math.abs(g.x - e.x), timeOnly || g.pane == null ? 0 : Math.abs(g.y - e.y)) < THRESHOLD) return;
            g.start = snapshot();
            // Freeze the displayed frame only once a drag is real. A double-click still focuses a live plot.
            if (grid.isPlaying()) grid.navigated(false);
        }
        Range t = g.start.time;
        if (g.pane == null) {
            Range next = navigator.drag(g.mode, domain, t, g.x, e.x);
            change(new View(next, manual));
            return;
        }
        Rectangle area = g.pane.area;
        if (g.mode == Mode.PAN) {
            double left = t.min() + (g.x - e.x) * t.span() / area.width;
            Range time = Scale.clamp(domain, left, Math.min(t.span(), domain.span()), t);
            int i = g.pane.index;
            Range y = g.start.levels.getOrDefault(i, fullY[i]);
            double bottom = y.min() + (e.y - g.y) * y.span() / area.height;
            change(timeOnly ? new View(time, manual) : withLevels(time, i, Scale.clamp(fullY[i], bottom, y.span(), y)));
        } else {
            g.reset = reverseDragResetsZoom && g.x - e.x >= THRESHOLD;
            if (g.reset) {
                selection = area;
                grid.requestPaint();
                return;
            }
            int x = Math.max(area.x, Math.min(area.x + area.width, e.x));
            int y = Math.max(area.y, Math.min(area.y + area.height, e.y));
            int w = Math.abs(g.x - x), h = timeOnly ? 0 : Math.abs(g.y - y);
            selection = w < THRESHOLD && h < THRESHOLD ? null : new Rectangle(
                    w < THRESHOLD ? area.x : Math.min(g.x, x), h < THRESHOLD ? area.y : Math.min(g.y, y),
                    w < THRESHOLD ? area.width : w, h < THRESHOLD ? area.height : h);
            grid.requestPaint();
        }
    }

    @FunctionalInterface
    interface Overlay {
        void fill(int x, int y, int width, int height, Color color, int alpha);
        default void highlight(Rectangle box, Color color, int rim) {
            int x = box.x, y = box.y, w = box.width, h = box.height;
            fill(x, y, w, h, color, 48);
            fill(x, y, w, 1, color, 245);
            fill(x, y + h - 1, w, 1, color, 245);
            fill(x, y, rim, h, color, 245);
            fill(x + w - rim, y, rim, h, color, 245);
        }
    }

    void draw(Overlay overlay, Theme theme) {
        navigator.draw(overlay, theme, window, domain);
        if (selection == null) return;
        // Pausing a live feed reveals the overview. Align the time band to the new plot height.
        if (timeOnly && gesture != null) {
            for (Pane p : panes) if (p.index == gesture.pane.index) {
                Rectangle original = gesture.pane.area;
                int left = p.area.x + (int) Math.round(fraction(selection.x - original.x, original.width) * p.area.width);
                int width = (int) Math.round(selection.width * (double) p.area.width / original.width);
                overlay.highlight(new Rectangle(left, p.area.y, Math.max(1, width), p.area.height), theme.accent, 1);
                return;
            }
        } else overlay.highlight(selection, theme.accent, 1);
    }
}
