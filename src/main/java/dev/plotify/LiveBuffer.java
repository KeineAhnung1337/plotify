package dev.plotify;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Bounded, thread-safe recording of synchronous channels. A complete frame has one
 * value per channel. Time is derived from the first timestamp and fixed sample period.
 * Use NaN for missing readings, including full missing frames.
 */
public final class LiveBuffer {
    private final List<String> names;
    private final long startMillis;
    private final int periodMillis, capacity;
    private final double[][] ring;
    private long frames;

    public LiveBuffer(List<String> names, long startMillis, int periodMillis, int capacity) {
        this.names = List.copyOf(names);
        if (this.names.isEmpty() || new HashSet<>(this.names).size() != this.names.size()
                || this.names.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Expected distinct nonblank channel names");
        }
        if (periodMillis < 1 || capacity < 1) throw new IllegalArgumentException("Positive period and capacity required");
        this.startMillis = startMillis;
        this.periodMillis = periodMillis;
        this.capacity = capacity;
        ring = new double[names.size()][capacity];
    }

    /** Copies one frame into the ring. The caller may reuse the array after return. */
    public synchronized void append(double... values) {
        if (values.length != ring.length) throw new IllegalArgumentException("One value per channel required");
        for (double value : values) if (Double.isInfinite(value)) throw new IllegalArgumentException("Infinite reading");
        int slot = (int) (frames % capacity);
        for (int i = 0; i < ring.length; i++) ring[i][slot] = values[i];
        frames++;
    }

    public List<String> names() { return names; }
    public int periodMillis() { return periodMillis; }
    public int capacity() { return capacity; }
    public synchronized long frameCount() { return frames; }
    public synchronized int size() { return (int) Math.min(frames, capacity); }

    /** Immutable point-in-time copy suitable for plotting, replay or export. */
    public record Snapshot(long totalFrames, int size, long firstMillis, int periodMillis, Chart chart) {
        public long lastMillis() {
            return firstMillis + Math.max(0, size - 1) * (long) periodMillis;
        }

        public ReplayClock replayClock() {
            if (size == 0) throw new IllegalStateException("Recording is empty");
            return new ReplayClock(firstMillis, size, periodMillis);
        }
    }

    public Snapshot snapshot() { return snapshot(capacity); }

    /** Capture up to the newest limit complete frames, keeping their original time base. */
    public Snapshot snapshot(int limit) {
        if (limit < 0) throw new IllegalArgumentException("Negative snapshot size");
        // Once the requested window is full, its size cannot shrink. Allocate the
        // large channel arrays outside the receiver lock in this steady state.
        int requested = Math.min(capacity, limit);
        double[][] copy = frameCount() >= requested ? new double[ring.length][requested] : null;
        int count;
        long end;
        synchronized (this) {
            end = frames;
            count = (int) Math.min(end, requested);
            if (copy == null) copy = new double[ring.length][count];
            int first = (int) ((end - count) % capacity);
            int segment = Math.min(count, capacity - first);
            for (int i = 0; i < ring.length; i++) {
                System.arraycopy(ring[i], first, copy[i], 0, segment);
                if (segment < count) System.arraycopy(ring[i], 0, copy[i], segment, count - segment);
            }
        }
        // Validate and index the owned arrays after releasing the receiver lock.
        long start = Math.addExact(startMillis, Math.multiplyExact(end - count, (long) periodMillis));
        var channels = new ArrayList<XYSeries>(ring.length);
        for (int i = 0; i < copy.length; i++) {
            channels.add(XYSeries.ownedRegular(names.get(i), start, periodMillis, copy[i]));
        }
        return new Snapshot(end, count, start, periodMillis,
                new Chart("Recording", "ms", "Value", ChartType.LINE, channels, null));
    }
}
