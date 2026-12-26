package dev.plotify.swt;

import dev.plotify.Chart;
import dev.plotify.ChartFactory;
import dev.plotify.ChartFilter;
import dev.plotify.ChartType;
import dev.plotify.Range;
import dev.plotify.SeriesView;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.MessageBox;

/**
 * Native SWT chart control. Call from the display thread. Range and series-only
 * changes are immediate. Y filters and predicates run on a cancellable worker.
 * SWT.Modify fires on completion, with an exception in Event.data on failure.
 */
public final class ChartCanvas extends Canvas {
    private Chart chart;
    private ChartFilter filter = ChartFilter.all();
    private ChartFilter requested = filter;
    private List<SeriesView> data;
    private Range full, domain;
    private Range playbackWindow;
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
        redraw();
    }

    private Image cache;
    private ChartPainter painter;
    private boolean dirty = true;
    private Point cursor;
    private Integer dragStart;
    private Range panStart;
    private Menu typeMenu;
    private ThreadPoolExecutor executor;
    private Future<?> task;
    private long revision;
    private RuntimeException failure;

    public ChartCanvas(Composite parent, int style) {
        this(parent, style, ChartFactory.createXYLineChart("", "", ""));
    }

    public ChartCanvas(Composite parent, int style, Chart chart) {
        super(parent, style | SWT.DOUBLE_BUFFERED | SWT.NO_BACKGROUND);
        setBackground(getDisplay().getSystemColor(SWT.COLOR_LIST_BACKGROUND));
        setChart(chart);
        createMenus();
        addPaintListener(e -> paint(e.gc));
        addListener(SWT.MouseDown, this::mouseDown);
        addListener(SWT.MouseUp, this::mouseUp);
        addListener(SWT.MouseMove, this::mouseMove);
        addListener(SWT.MouseExit, e -> { cursor = null; redraw(); });
        addListener(SWT.MouseDoubleClick, e -> {
            if (e.button == 1 && inside(e)) resetZoom();
        });
        addListener(SWT.MouseWheel, e -> {
            if (!inside(e)) return;
            Rectangle area = painter.frame.area;
            zoom((e.x - area.x) / (double) area.width, Math.pow(0.82, Math.signum(e.count)));
            e.doit = false;
        });
        addListener(SWT.KeyDown, this::keyDown);
        addDisposeListener(e -> {
            cancelFilter();
            if (executor != null) executor.shutdownNow();
            if (theme != null) theme.close();
            if (cache != null) cache.dispose();
            typeMenu.dispose();
            this.chart = null;
            painter = null;
            data = List.of();
            requested = filter = ChartFilter.all();
            failure = null;
        });
    }

    @Override public Point computeSize(int wHint, int hHint, boolean changed) {
        checkWidget();
        return new Point(wHint == SWT.DEFAULT ? 760 : wHint, hHint == SWT.DEFAULT ? 420 : hHint);
    }

    public Chart getChart() { checkWidget(); return chart; }

    /** Replace the data and reset the filter and viewport. */
    public void setChart(Chart chart) {
        checkWidget();
        this.chart = Objects.requireNonNull(chart);
        painter = null;
        cancelFilter();
        requested = filter = ChartFilter.all();
        failure = null;
        data = chart.filter(filter);
        playbackWindow = null;
        full = Scale.domain(data);
        resetZoom();
    }

    public void setChartType(ChartType type) {
        checkWidget();
        chart = chart.withType(type);
        invalidateChart();
    }

    public Range getVisibleRange() { checkWidget(); return domain; }

    /**
     * Move the plot and its zoom limits together, leaving data and filters indexed.
     * An empty part of the window stays blank. Pass null to fit the filtered data.
     */
    public void setPlaybackWindow(Range window) {
        checkWidget();
        if (window != null && !(window.max() > window.min())) {
            throw new IllegalArgumentException("The playback window needs a positive duration");
        }
        playbackWindow = window;
        full = window == null ? Scale.domain(data) : window;
        resetZoom();
    }

    /** Borrow the chart's current series color for a matching readout. Do not dispose it. */
    public Color getSeriesColor(int index) {
        checkWidget();
        Objects.checkIndex(index, chart.series().size());
        ensureTheme();
        return theme.line(index, chart.series().get(index).name());
    }

    public void setVisibleRange(Range range) {
        checkWidget();
        double min = Math.max(full.min(), range.min());
        double max = Math.min(full.max(), range.max());
        if (min >= max) throw new IllegalArgumentException("Expected a non-empty interval inside the data");
        domain = new Range(min, max);
        invalidateChart();
    }

    public void resetZoom() {
        checkWidget();
        domain = full;
        dragStart = null;
        panStart = null;
        invalidateChart();
    }

    /** The requested filter, including an in-progress request. */
    public ChartFilter getFilter() { checkWidget(); return requested; }
    public boolean isFiltering() { checkWidget(); return task != null; }
    public RuntimeException getFilterError() { checkWidget(); return failure; }

    /** Exact results of the last successful filter, independent of zoom and display sampling. */
    public List<SeriesView> getFilteredSeries() { checkWidget(); return data; }

    public void setFilter(ChartFilter next) {
        checkWidget();
        Objects.requireNonNull(next);
        cancelFilter();
        requested = next;
        failure = null;
        if (next.yRange() == null && next.predicate() == null) {
            finishFilter(next, chart.filter(next), null);
            return;
        }
        if (executor == null) {
            executor = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), r -> {
                Thread thread = new Thread(r, "Plotify filter");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.DiscardOldestPolicy());
        }
        long token = revision;
        Chart snapshot = chart;
        Display display = getDisplay();
        task = executor.submit(() -> {
            List<SeriesView> result;
            try {
                result = snapshot.filter(next);
            } catch (RuntimeException error) {
                postResult(display, token, next, null, error);
                return;
            }
            postResult(display, token, next, result, null);
        });
        redraw();
    }

    private void postResult(Display display, long token, ChartFilter next, List<SeriesView> result,
                            RuntimeException error) {
        try {
            display.asyncExec(() -> {
                if (!isDisposed() && token == revision) finishFilter(next, result, error);
            });
        } catch (SWTException e) {
            if (e.code != SWT.ERROR_DEVICE_DISPOSED) throw e;
        }
    }

    private void finishFilter(ChartFilter next, List<SeriesView> result, RuntimeException error) {
        task = null;
        failure = error;
        if (error == null) {
            data = result;
            painter = null;
            filter = next;
            full = playbackWindow == null ? Scale.domain(data) : playbackWindow;
            resetZoom();
        } else {
            requested = filter;
            redraw();
        }
        Event event = new Event();
        event.data = error;
        notifyListeners(SWT.Modify, event);
    }

    private void cancelFilter() {
        revision++;
        if (task != null) task.cancel(true);
        task = null;
    }

    public void openFilters() {
        checkWidget();
        new FilterDialog(this).open();
    }

    /** Export the currently displayed selection and zoom without UI controls. */
    public void savePng(Path path) {
        checkWidget();
        Rectangle size = getClientArea();
        if (size.isEmpty()) throw new IllegalStateException("Lay out the chart before exporting");
        ensureTheme();
        Image image = new Image(getDisplay(), size);
        try {
            render(image, size, false);
            ImageLoader loader = new ImageLoader();
            loader.data = new ImageData[] {image.getImageData()};
            loader.save(path.toString(), SWT.IMAGE_PNG);
        } finally {
            image.dispose();
        }
    }

    private void saveAs() {
        FileDialog dialog = new FileDialog(getShell(), SWT.SAVE);
        dialog.setFilterExtensions(new String[] {"*.png"});
        dialog.setFileName("chart.png");
        dialog.setOverwrite(true);
        String path = dialog.open();
        if (path == null) return;
        try {
            savePng(Path.of(path));
        } catch (RuntimeException error) {
            MessageBox box = new MessageBox(getShell(), SWT.ICON_ERROR | SWT.OK);
            box.setText("Export failed");
            box.setMessage(error.toString());
            box.open();
        }
    }

    private void invalidateChart() {
        dirty = true;
        redraw();
    }

    private void ensureTheme() {
        if (theme != null && theme.sourceBackground.equals(getBackground()) && theme.base.equals(getFont())) return;
        if (theme != null) theme.close();
        theme = new Theme(this, chartStyle);
        dirty = true;
    }

    private ChartPainter render(Image image, Rectangle area, boolean controls) {
        ChartPainter next = new ChartPainter(theme, chart, filter, area.width, area.height);
        GC gc = new GC(image);
        try {
            next.draw(gc, data, domain, controls, playbackWindow != null);
        } finally {
            gc.dispose();
        }
        return next;
    }

    private void paint(GC gc) {
        Rectangle area = getClientArea();
        if (area.isEmpty()) return;
        ensureTheme();
        if (cache == null || !cache.getBounds().equals(area)) {
            if (cache != null) cache.dispose();
            cache = new Image(getDisplay(), area.width, area.height);
            dirty = true;
        }
        if (dirty) {
            painter = render(cache, area, true);
            dirty = false;
        }
        gc.drawImage(cache, 0, 0);
        if (cursor != null && painter.frame != null) {
            if (dragStart == null) {
                painter.hover(gc, cursor);
            } else if (panStart == null) {
                Rectangle plot = painter.frame.area;
                int x = Math.max(plot.x, Math.min(cursor.x, plot.x + plot.width));
                gc.setBackground(theme.accent);
                gc.setAlpha(50);
                gc.fillRectangle(Math.min(x, dragStart), plot.y, Math.abs(x - dragStart), plot.height);
                gc.setAlpha(255);
            }
        }
        if (task != null || failure != null) {
            String status = failure == null ? "Filtering…" : "Filter failed";
            gc.setBackground(theme.tint);
            gc.setForeground(theme.accent);
            gc.drawString(status, Math.max(4, area.width - gc.stringExtent(status).x - 24), 58);
        }
    }

    private void createMenus() {
        Menu menu = new Menu(this);
        setMenu(menu);
        menuItem(menu, "Filters…\tCtrl+F", this::openFilters);
        menuItem(menu, "Clear filters", () -> setFilter(ChartFilter.all()));
        menuItem(menu, "Fit to data\t0", this::resetZoom);
        new MenuItem(menu, SWT.SEPARATOR);
        typeMenu = new Menu(this);
        for (ChartType type : ChartType.values()) {
            String name = type.name().substring(0, 1) + type.name().substring(1).toLowerCase(java.util.Locale.ROOT);
            menuItem(menu, name, () -> setChartType(type));
            menuItem(typeMenu, name, () -> setChartType(type));
        }
        new MenuItem(menu, SWT.SEPARATOR);
        menuItem(menu, "Export PNG…\tCtrl+S", this::saveAs);
    }

    private static void menuItem(Menu menu, String text, Runnable action) {
        MenuItem item = new MenuItem(menu, SWT.PUSH);
        item.setText(text);
        item.addListener(SWT.Selection, e -> action.run());
    }

    private boolean inside(Event e) {
        return painter != null && painter.frame != null && painter.frame.area.contains(e.x, e.y);
    }

    private ChartPainter.Target target(Event e) {
        if (painter != null) for (ChartPainter.Target t : painter.targets) {
            if (t.box().contains(e.x, e.y)) return t;
        }
        return null;
    }

    private void mouseDown(Event e) {
        if (e.button != 1) return;
        setFocus();
        ChartPainter.Target target = target(e);
        if (target != null) {
            switch (target.action()) {
                case TYPE -> {
                    Rectangle box = target.box();
                    typeMenu.setLocation(toDisplay(box.x, box.y + box.height));
                    typeMenu.setVisible(true);
                }
                case FILTER -> openFilters();
                case FIT -> resetZoom();
                case SAVE -> saveAs();
                case SERIES -> toggle(target.series());
            }
        } else if (inside(e)) {
            dragStart = e.x;
            panStart = (e.stateMask & SWT.SHIFT) == 0 ? null : domain;
        }
    }

    private void toggle(int index) {
        String name = chart.series().get(index).name();
        var names = new java.util.HashSet<String>();
        for (var s : chart.series()) {
            if (requested.includes(s.name()) != s.name().equals(name)) names.add(s.name());
        }
        setFilter(new ChartFilter(names.size() == chart.series().size() ? null : names,
                requested.xRange(), requested.yRange(), requested.predicate()));
    }

    private void mouseMove(Event e) {
        cursor = new Point(e.x, e.y);
        int icon = target(e) != null ? SWT.CURSOR_HAND : inside(e) ? SWT.CURSOR_CROSS : SWT.CURSOR_ARROW;
        setCursor(getDisplay().getSystemCursor(icon));
        if (panStart != null && painter != null && painter.frame != null) {
            double delta = (dragStart - e.x) * panStart.span() / painter.frame.area.width;
            domain = Scale.clamp(full, panStart.min() + delta, panStart.span(), domain);
            invalidateChart();
        } else {
            redraw();
        }
    }

    private void mouseUp(Event e) {
        if (e.button != 1 || dragStart == null) return;
        if (panStart == null && Math.abs(e.x - dragStart) >= 5 && painter.frame != null) {
            double a = painter.frame.xAt(Math.min(e.x, dragStart));
            double b = painter.frame.xAt(Math.max(e.x, dragStart));
            if (a < b) domain = new Range(a, b);
        }
        dragStart = null;
        panStart = null;
        invalidateChart();
    }

    private void zoom(double fraction, double factor) {
        domain = Scale.zoom(full, domain, fraction, factor);
        invalidateChart();
    }

    private void keyDown(Event e) {
        if ((e.stateMask & SWT.MOD1) != 0) {
            if (e.keyCode == 'f') openFilters();
            if (e.keyCode == 's') saveAs();
        } else {
            switch (e.character) {
                case '0', SWT.ESC -> resetZoom();
                case '+', '=' -> zoom(0.5, 0.8);
                case '-' -> zoom(0.5, 1.25);
            }
        }
    }
}
