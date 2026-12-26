package dev.plotify.swt;

import dev.plotify.ChartFilter;
import dev.plotify.LiveBuffer;
import dev.plotify.Range;
import dev.plotify.SeriesView;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.function.Supplier;

/** A single worker for one grid. No SWT objects are touched during preparation. */
final class GridWorker implements AutoCloseable {
    record Trace(String value, List<int[]> lines, boolean atEnd, boolean clipped) {}
    record Frame(long version, Range window, List<Trace> traces, RuntimeException error,
                 List<SeriesView> liveViews) {}

    record Live(LiveBuffer buffer, ChartFilter filter, int durationMillis) {
        List<SeriesView> select(LiveBuffer.Snapshot snapshot) {
            return snapshot.chart().series().stream().filter(s -> filter.includes(s.name()))
                    .map(filter::apply).toList();
        }
    }

    /** A layout snapshot. Only the worker accesses the reusable scratch buffers. */
    static final class Projection {
        private final SeriesView view;
        private final int channel;
        private final Range levels;
        private final int left, top, width, height, units;
        private final int[] indices, points;

        Projection(SeriesView view, Range levels, int left, int top, int width, int height) {
            this(view, levels, left, top, width, height, 1);
        }

        Projection(SeriesView view, Range levels, int left, int top, int width, int height, int units) {
            this(view, levels, left, top, width, height, units, 0);
        }

        Projection(SeriesView view, Range levels, int left, int top, int width, int height, int units, int channel) {
            this.channel = channel;
            this.units = units;
            this.view = view;
            this.levels = levels;
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            indices = new int[4 * (width + 1)];
            points = new int[8 * (width + 1)];
        }

        private Projection(Projection source, Range levels) {
            channel = source.channel;
            view = source.view;
            this.levels = levels;
            left = source.left;
            top = source.top;
            width = source.width;
            height = source.height;
            units = source.units;
            // All versions are consumed serially on the same worker.
            indices = source.indices;
            points = source.points;
        }

        Projection withLevels(Range next) {
            return levels.equals(next) ? this : new Projection(this, next);
        }

        Trace project(Range window, DecimalFormat format) {
            return project(window, format, view);
        }

        Trace project(Range window, DecimalFormat format, SeriesView input) {
            SeriesView live = input.window(window);
            if (live.size() == 0) return new Trace("—", List.of(), false, false);
            int end = live.size() - 1;
            boolean atEnd = live.x(end) == window.max() && levels.contains(live.y(end));
            boolean clipped = false;
            String number = format.format(live.y(end));
            // Anchor dense buckets to recording time. A moving viewport should
            // translate history, not choose different extrema on every paint.
            double perPixel = window.span() / width;
            double quantum = perPixel >= 1 ? Math.ceil(perPixel) : Math.scalb(1.0, Math.getExponent(perPixel) + 1);
            double begin = Math.floor(window.min() / quantum) * quantum;
            double finish = begin + quantum * (width + 1);
            Range buckets = Double.isFinite(begin) && Double.isFinite(finish)
                    && begin <= window.min() && finish >= window.max() ? new Range(begin, finish) : window;
            int count = live.sampleInto(buckets, width + 1, indices);
            double sx = units * width / window.span(), sy = units * height / levels.span();
            double origin = input == view ? input.x(0) : 0;
            long scroll = Math.round((window.min() - origin) * sx);
            List<int[]> lines = new ArrayList<>(1);
            int n = 0, last = -1;
            for (int j = 0; j < count; j++) {
                int i = indices[j];
                if (last >= 0 && !live.connected(last, i)) {
                    lines.add(Arrays.copyOf(points, n));
                    n = 0;
                }
                last = i;
                int x = left * units + (int) (Math.round((live.x(i) - origin) * sx) - scroll);
                double value = live.y(i);
                double offset = (levels.max() - value) * sy;
                if (!Double.isFinite(offset)) offset = (1 - Scale.fraction(value, levels)) * height * units;
                if (offset < 0 || offset > height * units) {
                    clipped = true;
                    // Bound offscreen coordinates before conversion to native integers.
                    offset = Math.max(-1_000_000, Math.min(1_000_000, offset));
                }
                int y = top * units + (int) Math.round(offset);
                if (n > 0 && x == points[n - 2] && y == points[n - 1]) continue;
                points[n++] = x;
                points[n++] = y;
            }
            if (n != 0) lines.add(Arrays.copyOf(points, n));
            return new Trace(number, lines, atEnd, clipped);
        }
    }

    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, r -> {
        Thread thread = new Thread(r, "Plotify grid worker");
        thread.setDaemon(true);
        return thread;
    });
    private final DecimalFormat numbers = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private final AtomicReference<Frame> latest = new AtomicReference<>();
    private final Consumer<Runnable> dispatch;
    private final Consumer<Frame> accept;
    private Future<?> frames, loading, overview;
    private volatile long version;
    private long loadVersion;
    private volatile boolean closed;

    GridWorker(Consumer<Runnable> dispatch, Consumer<Frame> accept) {
        this.dispatch = dispatch;
        this.accept = accept;
        executor.setRemoveOnCancelPolicy(true);
        executor.setKeepAliveTime(15, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
    }

    void cancelFrames() {
        version++;
        if (frames != null) frames.cancel(false);
        frames = null;
    }

    void schedule(List<Projection> layout, Range still, LongFunction<Range> clock, long intervalNanos) {
        schedule(layout, still, clock, intervalNanos, null);
    }

    void schedule(List<Projection> layout, Range still, LongFunction<Range> clock, long intervalNanos, Live feed) {
        cancelFrames();
        long[] lastPublished = {-1};
        long token = version;
        long[] lastTick = {Long.MIN_VALUE};
        Runnable compute = () -> {
            if (closed || token != version) return;
            long now = System.nanoTime();
            // Ignore catch-up ticks after a slow filter or a suspended machine.
            if (lastTick[0] != Long.MIN_VALUE && now - lastTick[0] < intervalNanos / 2) return;
            lastTick[0] = now;
            Frame frame;
            try {
                Range window = clock == null ? still : clock.apply(now);
                List<SeriesView> update = null;
                if (feed != null) {
                    // Do not build snapshots faster than the display can accept them.
                    long total = feed.buffer.frameCount();
                    if (total == 0 || latest.get() != null || lastPublished[0] == total) return;
                    int limit = (int) Math.min(feed.buffer.capacity(), 1L + feed.durationMillis / feed.buffer.periodMillis());
                    var snapshot = feed.buffer.snapshot(limit);
                    if (snapshot.size() == 0 || token != version) return;
                    lastPublished[0] = snapshot.totalFrames();
                    update = feed.select(snapshot);
                    double end = snapshot.lastMillis();
                    window = new Range(end - feed.durationMillis, end);
                }
                if (window.span() <= 0 || !Double.isFinite(window.span()) || window.span() != still.span()) {
                    throw new IllegalArgumentException("The clock must return a fixed duration matching the playback window");
                }
                var traces = new ArrayList<Trace>(layout.size());
                for (Projection plot : layout) {
                    if (token != version) return;
                    traces.add(update == null ? plot.project(window, numbers)
                            : plot.project(window, numbers, update.get(plot.channel)));
                }
                frame = new Frame(token, window, traces, null, update);
            } catch (RuntimeException error) {
                frame = new Frame(token, still, List.of(), error, null);
            }
            // Only the transition from empty to full posts a UI callback.
            // If the display is busy, replace the pending frame in place.
            if (!closed && version == token && latest.getAndSet(frame) == null) {
                dispatch.accept(() -> {
                    Frame ready = latest.getAndSet(null);
                    if (!closed && ready != null && ready.version == version) accept.accept(ready);
                });
            }
            // End the periodic Future after publishing an error. Otherwise a later
            // tick can overwrite the failure before the display drains its queue.
            if (frame.error() != null) throw frame.error();
        };
        frames = clock == null && feed == null ? executor.submit(compute)
                : executor.scheduleAtFixedRate(compute, 0, intervalNanos, TimeUnit.NANOSECONDS);
    }

    void overview(Projection projection, Range domain, Consumer<Trace> ready) {
        if (overview != null) overview.cancel(false);
        overview = executor.submit(() -> {
            Trace trace = projection.project(domain, numbers);
            if (!closed) dispatch.accept(() -> {
                if (!closed) ready.accept(trace);
            });
        });
    }

    void cancelLoad() {
        loadVersion++;
        if (loading != null) loading.cancel(true);
        loading = null;
    }

    void load(Supplier<List<SeriesView>> source, BiConsumer<List<SeriesView>, RuntimeException> callback) {
        cancelLoad();
        long token = loadVersion;
        loading = executor.submit(() -> {
            try {
                List<SeriesView> result = List.copyOf(source.get());
                if (!closed) dispatch.accept(() -> {
                    if (!closed && loadVersion == token) callback.accept(result, null);
                });
            } catch (RuntimeException error) {
                if (!closed) dispatch.accept(() -> {
                    if (!closed && loadVersion == token) callback.accept(null, error);
                });
            }
        });
    }

    @Override public void close() {
        closed = true;
        cancelFrames();
        cancelLoad();
        latest.set(null);
        executor.shutdownNow();
    }
}
