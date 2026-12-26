package dev.plotify;

/**
 * Thread-safe looping clock for uniformly timed recordings. All timestamps and
 * window durations are milliseconds. Supply System.nanoTime() for the clock input.
 */
public final class ReplayClock {
    private final long firstMillis;
    private final int frames, periodMillis;
    private int anchorFrame;
    private long anchorTime;
    private double speed = 1;
    private boolean playing;

    public ReplayClock(long firstMillis, int frames, int periodMillis) {
        if (frames < 1 || periodMillis < 1) throw new IllegalArgumentException("Positive frame count and period required");
        this.firstMillis = firstMillis;
        this.frames = frames;
        this.periodMillis = periodMillis;
    }

    /** The frame at the given monotonic time, including elapsed frames during slow paints. */
    public synchronized int frameAt(long now) {
        if (!playing) return anchorFrame;
        double elapsed = Math.max(0, now - anchorTime) * speed / (periodMillis * 1_000_000.0);
        return (int) ((anchorFrame + (long) elapsed % frames) % frames);
    }

    public synchronized void seek(int frame, long now) {
        anchorFrame = Math.max(0, Math.min(frames - 1, frame));
        anchorTime = now;
    }

    public synchronized boolean playing() { return playing; }

    public synchronized void play(boolean enabled, long now) {
        seek(frameAt(now), now);
        playing = enabled;
    }

    public synchronized void speed(double factor, long now) {
        if (factor <= 0 || !Double.isFinite(factor)) throw new IllegalArgumentException("Invalid speed");
        seek(frameAt(now), now);
        speed = factor;
    }

    /** A trailing window including the current sample. */
    public Range windowAt(long now, int durationMillis) {
        return windowForFrame(frameAt(now), durationMillis);
    }

    public Range windowForFrame(int frame, int durationMillis) {
        if (durationMillis < 1) throw new IllegalArgumentException("Positive window duration required");
        if (frame < 0 || frame >= frames) throw new IndexOutOfBoundsException(frame);
        double end = firstMillis + (double) frame * periodMillis;
        return new Range(end - durationMillis, end);
    }
}
