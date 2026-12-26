package dev.plotify.swt;

import dev.plotify.LiveBuffer;
import dev.plotify.Range;
import dev.plotify.Chart;
import dev.plotify.ChartFilter;
import dev.plotify.SeriesView;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongFunction;
import java.util.function.Supplier;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;

/**
 * Independent, synchronized time plots on one SWT surface. X values are milliseconds.
 * Supply indexed views once, then move the playback window. Each plot keeps its
 * own vertical scale. Double-click to enlarge one plot or restore the grid.
 */
public final class TimeSeriesGrid extends Canvas {
    private final GridWorker worker;
    private List<GridWorker.Trace> traces = List.of();
    private LongFunction<Range> clock;
    private GridWorker.Live feed;
    private long intervalNanos;
    private List<SeriesView> views = List.of();
    private final GridNavigation navigation;
    private final List<Plot> plots = new ArrayList<>();
    private int focused = -1;
    private Theme theme;
    private ChartStyle chartStyle = ChartStyle.system();

    public ChartStyle getChartStyle() { checkWidget(); return chartStyle; }

    /** Apply a new immutable style on the display thread. */
    public void setChartStyle(ChartStyle style) {
        checkWidget();
        chartStyle = Objects.requireNonNull(style);
        if (theme != null) theme.close();
        theme = null;
        dirty = true;
        requestPaint();
    }

    private Image axes;
    private int columns;
    private boolean dirty = true;
    private boolean resumeOnPaint;
    private boolean relabel;
    private final Runnable updateTicks = () -> {
        if (!isDisposed()) {
            relabel = true;
            requestPaint();
        }
    };
    private OpenGlGrid gpu;
    private String fallback;


    public TimeSeriesGrid(Composite parent, int style) {
        super(parent, style | SWT.DOUBLE_BUFFERED | SWT.NO_BACKGROUND);
        Display display = getDisplay();
        worker = new GridWorker(action -> {
            try {
                display.asyncExec(action);
            } catch (SWTException e) {
                if (e.code != SWT.ERROR_DEVICE_DISPOSED) throw e;
            }
        }, this::receive);
        setBackground(display.getSystemColor(SWT.COLOR_LIST_BACKGROUND));
        addPaintListener(e -> { if (gpu == null) paint(e.gc); });
        navigation = new GridNavigation(this);
        addListener(SWT.Resize, e -> {
            navigation.cancel();
            if (gpu != null) gpu.resize(getClientArea());
        });
        addListener(SWT.Hide, e -> {
            navigation.cancel();
            suspendFrames();
        });
        // SWT.Show can fire before getVisible() changes. The first paint also
        // handles an enclosing workbench stack being brought back to the front.
        addListener(SWT.Show, e -> requestPaint());
        addDisposeListener(e -> {
            display.timerExec(-1, updateTicks);
            worker.close();
            if (axes != null) axes.dispose();
            if (theme != null) theme.close();
            // A closed workbench part may retain the widget until it is reopened.
            gpu = null;
            clock = null;
            feed = null;
            plots.clear();
            views = List.of();
            traces = List.of();
            navigation.navigator.reset();
        });
        if (Boolean.getBoolean("plotify.opengl")) setOpenGlEnabled(true);
    }

    /** Try desktop OpenGL with optional JNA. Returns the active state after the request. */
    public boolean setOpenGlEnabled(boolean enable) {
        checkWidget();
        fallback = null;
        if (enable && gpu == null) {
            try {
                gpu = new OpenGlGrid(this);
                var child = gpu.canvas;
                child.addPaintListener(e -> { if (gpu != null) paint(e.gc); });
                for (int type : new int[]{SWT.MouseDown, SWT.MouseUp, SWT.MouseMove, SWT.MouseWheel, SWT.MouseHorizontalWheel, SWT.MouseDoubleClick, SWT.KeyDown}) {
                    child.addListener(type, event -> notifyListeners(type, event));
                }
            } catch (RuntimeException | LinkageError | SWTError error) {
                disableGl(error);
            }
        } else if (!enable && gpu != null) {
            disableGl(null);
        }
        dirty = true;
        requestPaint();
        return gpu != null;
    }

    private void disableGl(Throwable cause) {
        OpenGlGrid previous = gpu;
        gpu = null;
        if (cause != null) fallback = cause.toString();
        if (previous != null && !previous.canvas.isDisposed()) {
            // GTK can still have native window events queued after swapBuffers.
            // Unmap the surface first and let SWT finish dispatching before disposal.
            var surface = previous.canvas;
            surface.setVisible(false);
            getDisplay().asyncExec(() -> {
                if (!surface.isDisposed()) surface.dispose();
            });
        }
        dirty = true;
        requestPaint();
    }

    public String getRenderer() {
        checkWidget();
        return gpu == null ? "SWT" : "OpenGL: " + gpu.renderer;
    }

    public String getOpenGlFailure() { checkWidget(); return fallback; }

    void requestPaint() {
        if (gpu == null) redraw();
        else gpu.canvas.redraw();
    }

    /** Apply all selection rules on this grid's worker, omitting hidden plots. */
    public void setFilter(Chart chart, ChartFilter filter) {
        checkWidget();
        Objects.requireNonNull(chart);
        Objects.requireNonNull(filter);
        loadSeries(() -> chart.filter(filter).stream()
                .filter(v -> filter.includes(v.source().name())).toList());
    }

    /** Replace the indexed data and detach a live feed. Pause first to stop an existing replay clock. */
    public void setSeries(List<SeriesView> views) {
        checkWidget();
        List<SeriesView> next = List.copyOf(views);
        worker.cancelLoad();
        worker.cancelFrames();
        feed = null;
        this.views = next;
        navigation.reset(this.views);
        focused = -1;
        dirty = true;
        requestPaint();
    }

    /**
     * Load or filter data on this grid's worker. The supplier must not touch widgets.
     * SWT.Modify is sent on completion, with an exception in Event.data on failure.
     */
    public void loadSeries(Supplier<List<SeriesView>> source) {
        checkWidget();
        worker.load(Objects.requireNonNull(source), (result, error) -> {
            if (isDisposed()) return;
            if (error == null) setSeries(result);
            Event e = new Event();
            e.data = error;
            notifyListeners(SWT.Modify, e);
        });
    }

    /**
     * Request frames on the grid's worker. The clock receives System.nanoTime()
     * and returns a window of the configured duration, without accessing SWT.
     * SWT.Selection carries each accepted range, or a clock error, in Event.data.
     */
    public void play(LongFunction<Range> clock, int delayMillis) {
        checkWidget();
        if (delayMillis < 1) throw new IllegalArgumentException("Positive delay required");
        startPlayback(clock, delayMillis * 1_000_000L);
    }

    /** Target a refresh rate without adding preparation time to the frame interval. */
    public void playAtRate(LongFunction<Range> clock, int framesPerSecond) {
        checkWidget();
        if (framesPerSecond < 1 || framesPerSecond > 240) throw new IllegalArgumentException("Expected 1 to 240 Hz");
        startPlayback(clock, 1_000_000_000L / framesPerSecond);
    }

    private void startPlayback(LongFunction<Range> clock, long interval) {
        Objects.requireNonNull(clock);
        navigation.clearHistory();
        detachLive();
        this.clock = clock;
        intervalNanos = interval;
        schedule();
    }

    /** Follow a fixed-rate receiver. Inspection holds the visible data while the receiver continues. */
    public void follow(LiveBuffer buffer, int durationMillis, int framesPerSecond) {
        follow(buffer, durationMillis, framesPerSecond, ChartFilter.all());
    }

    /** Filtering, snapshot creation and frame geometry run on the grid worker. */
    public void follow(LiveBuffer buffer, int durationMillis, int framesPerSecond, ChartFilter filter) {
        checkWidget();
        Objects.requireNonNull(buffer);
        Objects.requireNonNull(filter);
        if (durationMillis <= 0 || framesPerSecond < 1 || framesPerSecond > 240) {
            throw new IllegalArgumentException("Expected a positive duration and 1 to 240 Hz");
        }
        GridWorker.Live live = new GridWorker.Live(buffer, filter, durationMillis);
        clock = null;
        setSeries(live.select(buffer.snapshot(0)));
        navigation.window = new Range(-durationMillis, 0);
        intervalNanos = 1_000_000_000L / framesPerSecond;
        feed = live;
    }

    public boolean isFollowing() { checkWidget(); return feed != null; }

    private void detachLive() {
        if (feed == null) return;
        feed = null;
        worker.cancelFrames();
        dirty = true;
        requestPaint();
    }

    /** Restrict drag selection, panning and wheel gestures to the shared time axis. */
    public void setTimeZoomOnly(boolean enabled) {
        checkWidget();
        if (navigation.timeOnly == enabled) return;
        navigation.timeOnly(enabled);
        dirty = true;
        requestPaint();
    }

    public boolean isTimeZoomOnly() { checkWidget(); return navigation.timeOnly; }

    /** When enabled, a left-button drag towards the left fits the data on release. */
    public void setReverseDragResetsZoom(boolean enabled) {
        checkWidget();
        navigation.cancel();
        navigation.reverseDragResetsZoom = enabled;
    }

    public boolean isReverseDragResetsZoom() { checkWidget(); return navigation.reverseDragResetsZoom; }

    public void pause() {
        checkWidget();
        detachLive();
        clock = null;
        worker.cancelFrames();
        if (traces.isEmpty()) schedule();
    }

    public boolean isPlaying() { checkWidget(); return clock != null || feed != null; }

    private void suspendFrames() {
        worker.cancelFrames();
        resumeOnPaint = true;
    }

    private void schedule() {
        if (dirty) return;
        if (!isVisible()) {
            suspendFrames();
            return;
        }
        resumeOnPaint = false;
        worker.schedule(plots.stream().map(Plot::projection).toList(), navigation.window, clock, intervalNanos, feed);
    }

    private void receive(GridWorker.Frame frame) {
        if (isDisposed() || dirty) return;
        if (frame.error() == null) {
            if (!isVisible()) {
                suspendFrames();
                return;
            }
            navigation.window = frame.window();
            if (frame.liveViews() != null) {
                views = frame.liveViews();
                if (navigation.updateLive(views)) {
                    // Reproject once using the expanded bounds before publishing the frame.
                    relabel = true;
                    schedule();
                    return;
                }
            }
            traces = frame.traces();
            requestPaint();
        } else {
            clock = null;
            detachLive();
            worker.cancelFrames();
        }
        if (isPlaying() || frame.error() != null) {
            Event event = new Event();
            event.data = frame.error() == null ? navigation.window : frame.error();
            notifyListeners(SWT.Selection, event);
        }
    }

    public List<SeriesView> getSeries() { checkWidget(); return views; }
    public Range getVisibleRange() { checkWidget(); return navigation.window; }

    /** Scroll without invalidating the cached axes when the interval stays the same. */
    public void setPlaybackWindow(Range range) {
        checkWidget();
        if (range.span() <= 0 || !Double.isFinite(range.span())) throw new IllegalArgumentException("Invalid time span");
        detachLive();
        navigation.clearHistory();
        if (range.span() != navigation.window.span()) dirty = true;
        navigation.window = range;
        if (dirty) requestPaint();
        else schedule();
    }

    /** Zoom all plots about a horizontal fraction. Stops playback for inspection. */
    public void zoomAt(double fraction, double factor) {
        checkWidget();
        navigation.zoom(fraction, factor);
    }

    /** Zoom one channel. Fraction zero means the lower Y bound, one the upper. */
    public void zoomYAt(int index, double fraction, double factor) {
        checkWidget();
        navigation.zoomY(Objects.checkIndex(index, views.size()), fraction, factor);
    }

    public Range getVisibleYRange(int index) {
        checkWidget();
        return navigation.levels(Objects.checkIndex(index, views.size()));
    }

    /** Reset the shared time extent and every individual Y scale. */
    public void fitToData() { checkWidget(); navigation.fit(); }

    public boolean canZoomBack() { checkWidget(); return navigation.hasHistory(true); }
    public boolean canZoomForward() { checkWidget(); return navigation.hasHistory(false); }
    public void zoomBack() { checkWidget(); navigation.history(true); }
    public void zoomForward() { checkWidget(); navigation.history(false); }

    /** Show a draggable overview when there is enough room. */
    public void setNavigatorVisible(boolean visible) {
        checkWidget();
        if (visible == isNavigatorVisible()) return;
        navigation.cancel();
        navigation.navigator.visible(visible);
        dirty = true;
        requestPaint();
    }

    public boolean isNavigatorVisible() { checkWidget(); return navigation.navigator.visible(); }

    void navigated(boolean labelsChanged) {
        detachLive();
        clock = null;
        if (labelsChanged) getDisplay().timerExec(75, updateTicks);
        schedule();
        Event e = new Event();
        e.detail = SWT.DRAG;
        e.data = navigation.window;
        notifyListeners(SWT.Selection, e);
    }

    /** Use zero to adapt to the available space. */
    public void setColumns(int count) {
        checkWidget();
        if (count < 0) throw new IllegalArgumentException("Negative column count");
        columns = count;
        dirty = true;
        requestPaint();
    }

    public int getFocusedPlot() { checkWidget(); return focused; }

    /** Use -1 to show the grid again. Fires SWT.DefaultSelection on a focus change. */
    public void focusPlot(int index) {
        checkWidget();
        if (index < -1 || index >= views.size()) throw new IllegalArgumentException("Unknown plot");
        if (focused == index) return;
        navigation.cancel();
        focused = index;
        dirty = true;
        requestPaint();
        notifyListeners(SWT.DefaultSelection, null);
    }

    private void paint(GC gc) {
        Rectangle area = getClientArea();
        if (area.isEmpty()) return;
        if (theme == null || !theme.base.equals(getFont()) || !theme.sourceBackground.equals(getBackground())) {
            if (theme != null) theme.close();
            theme = new Theme(this, chartStyle);
            dirty = true;
        }
        if (axes == null || !area.equals(axes.getBounds())) {
            if (axes != null) axes.dispose();
            axes = new Image(getDisplay(), area.width, area.height);
            dirty = true;
        }
        if (dirty || relabel) {
            boolean layoutChanged = dirty;
            GC background = new GC(axes);
            try { layoutPlots(background, area); } finally { background.dispose(); }
            dirty = false;
            relabel = false;
            if (gpu != null) gpu.invalidate();
            if (layoutChanged) {
                traces = List.of();
                schedule();
            }
        }
        if (resumeOnPaint) schedule();
        int lineWidth = chartStyle.lineWidth() == 0 ? (plots.size() <= 12 ? 2 : 1) : chartStyle.lineWidth();
        if (gpu != null) {
            try {
                gpu.begin(axes, theme, lineWidth);
                for (int i = 0; i < traces.size(); i++) {
                    Plot p = plots.get(i);
                    gpu.number(traces.get(i).value(), p.box.x + p.box.width - 10, p.titleY, p.color);
                }
                gpu.beginLines();
                for (int i = 0; i < traces.size(); i++) gpu.trace(traces.get(i), plots.get(i).color, plots.get(i).area);
                gpu.finish(navigation, theme);
            } catch (RuntimeException | LinkageError | SWTError error) {
                OpenGlGrid failed = gpu;
                getDisplay().asyncExec(() -> {
                    if (!isDisposed() && gpu == failed) disableGl(error);
                });
            }
            return;
        }
        gc.drawImage(axes, 0, 0);
        gc.setFont(theme.emphasis);
        gc.setAntialias(plots.size() <= 12 ? SWT.ON : SWT.OFF);
        gc.setLineWidth(lineWidth);
        gc.setLineJoin(SWT.JOIN_ROUND);
        for (int i = 0; i < traces.size(); i++) {
            GridWorker.Trace trace = traces.get(i);
            Plot plot = plots.get(i);
            plot.draw(gc, trace);
        }
        navigation.draw((x, y, width, height, color, alpha) -> {
            gc.setAlpha(alpha);
            gc.setBackground(color);
            gc.fillRectangle(x, y, width, height);
        }, theme);
        gc.setAlpha(255);
    }

    private void layoutPlots(GC gc, Rectangle area) {
        gc.setBackground(theme.background);
        gc.fillRectangle(area);
        gc.setFont(theme.base);
        plots.clear();
        navigation.panes.clear();
        int n = focused < 0 ? views.size() : 1;
        int overview = Math.max(0, focused);
        int height = navigation.navigator.layout(gc, area, theme, n == 0 || feed != null ? null : views.get(overview),
                overview, navigation.domain, worker, updateTicks);
        area = new Rectangle(area.x, area.y, area.width, height);
        if (n == 0) {
            ChartPainter.text(gc, "No messages selected", 20, 20, theme.muted);
            return;
        }
        int cols = columns;
        if (cols == 0) {
            if (n == 40) cols = area.width >= 1180 || area.height < 700 ? 8 : 5;
            else cols = (int) Math.round(Math.sqrt((double) n * area.width / (1.85 * area.height)));
        }
        cols = Math.max(1, Math.min(n, cols));
        int rows = (n + cols - 1) / cols;
        String[][] labels = new String[6][];
        for (int i = 0; i < n; i++) {
            int row = i / cols, col = i % cols;
            int x = col * area.width / cols, y = row * area.height / rows;
            int right = (col + 1) * area.width / cols;
            int bottom = (row + 1) * area.height / rows;
            Plot plot = new Plot(focused < 0 ? i : focused, new Rectangle(x, y, right - x, bottom - y));
            plots.add(plot);
            navigation.panes.add(new GridNavigation.Pane(plot.index, plot.box, plot.area));
            int ticks = plot.area.width > 450 ? 5 : plot.area.width >= 125 ? 2 : 1;
            if (labels[ticks] == null) labels[ticks] = Scale.timeLabels(navigation.window.span(), ticks);
            plot.axes(gc, labels[ticks]);
        }
    }

    private final class Plot {
        final int index;
        final SeriesView view;
        final Rectangle box, area;
        final Color color;
        final Range levels;
        final int titleY;
        final int rows;
        GridWorker.Projection projection;

        Plot(int index, Rectangle box) {
            this.index = index;
            this.box = box;
            view = views.get(index);
            color = theme.line(index, view.source().name());
            int header = box.height >= 115 ? 32 : 23;
            titleY = box.y + (box.height >= 115 ? 6 : 2);
            int left = box.width >= 600 ? 84 : box.width >= 340 ? 64 : box.width >= 150 ? 39 : 24;
            int bottom = box.height > 76 ? 23 : 8;
            area = new Rectangle(box.x + left, box.y + header, Math.max(1, box.width - left - 12),
                    Math.max(1, box.height - header - bottom));
            rows = area.height >= 220 ? 5 : area.height >= 100 ? 4 : 2;
            levels = navigation.levels(index);
        }

        GridWorker.Projection projection() {
            Range visible = navigation.levels(index);
            if (projection == null) {
                projection = new GridWorker.Projection(views.get(index), visible, area.x, area.y, area.width, area.height,
                        gpu == null ? 1 : OpenGlGrid.UNITS, index);
            } else projection = projection.withLevels(visible);
            return projection;
        }

        void axes(GC gc, String[] labels) {
            gc.setFont(theme.base);
            gc.setForeground(theme.border);
            gc.drawLine(box.x, box.y, box.x + box.width, box.y);
            gc.drawLine(box.x, box.y, box.x, box.y + box.height);
            gc.setBackground(color);
            gc.fillRectangle(box.x + 9, titleY + 4, 3, 11);
            String name = view.source().name();
            int available = box.width - 80;
            if (gc.stringExtent(name).x > available) name = name.replace("MSG ", "M");
            ChartPainter.text(gc, name, box.x + 17, titleY, theme.ink);
            if (area.height < 12) return;
            int right = area.x + area.width, bottom = area.y + area.height;
            int line = gc.getFontMetrics().getHeight();
            double rowStep = levels.span() / rows;
            DecimalFormat format = Scale.format(rowStep / 100, levels);
            for (int j = 0; j <= rows; j++) {
                int y = bottom - j * area.height / rows;
                if (theme.style.gridLines() || j == 0) {
                    gc.setForeground(theme.style.gridLines() ? theme.grid : theme.border);
                    gc.drawLine(area.x, y, right, y);
                }
                if (j != 0 && j != rows && area.height / rows < line + 2) continue;
                double level = levels.at((double) j / rows);
                String label = format.format(level);
                int x = area.x - 5 - gc.stringExtent(label).x;
                if (x < box.x + 2 && format.getMaximumFractionDigits() > 0) {
                    DecimalFormat compact = Scale.format(rowStep / 10, levels);
                    label = compact.format(level);
                    x = area.x - 5 - gc.stringExtent(label).x;
                }
                if (x >= box.x + 2) ChartPainter.text(gc, label, x, y - line / 2, theme.muted);
            }
            int ticks = labels.length - 1;
            int nextLabel = right - gc.stringExtent(labels[ticks]).x;
            int lastRight = area.x - 6;
            for (int j = 0; j <= ticks; j++) {
                int x = area.x + j * area.width / ticks;
                if (theme.style.gridLines() || j == 0) {
                    gc.setForeground(theme.style.gridLines() ? theme.grid : theme.border);
                    gc.drawLine(x, area.y, x, bottom);
                }
                if (box.height <= 76) continue;
                String label = labels[j];
                int width = gc.stringExtent(label).x;
                int left = j == 0 ? x : j == ticks ? x - width : x - width / 2;
                if (left < lastRight + 6 || (j < ticks && left + width + 6 > nextLabel)) continue;
                ChartPainter.text(gc, label, left, bottom + 2, theme.muted);
                lastRight = left + width;
            }
        }

        void draw(GC gc, GridWorker.Trace trace) {
            gc.setForeground(color);
            String number = trace.value();
            gc.drawString(number, box.x + box.width - gc.stringExtent(number).x - 10, titleY, true);
            if (area.height < 12 || trace.lines().isEmpty()) return;
            Rectangle previous = null;
            if (trace.clipped()) {
                previous = gc.getClipping();
                gc.setClipping(previous.intersection(new Rectangle(area.x, area.y, area.width + 1, area.height + 1)));
            }
            for (int[] points : trace.lines()) {
                if (points.length == 2) gc.drawPoint(points[0], points[1]);
                else gc.drawPolyline(points);
            }
            if (previous != null) gc.setClipping(previous);
            if (trace.atEnd()) {
                int[] end = trace.lines().get(trace.lines().size() - 1);
                gc.setBackground(color);
                gc.fillOval(end[end.length - 2] - 2, end[end.length - 1] - 2, 5, 5);
            }
        }
    }
}
