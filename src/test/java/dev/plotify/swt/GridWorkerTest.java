package dev.plotify.swt;

import dev.plotify.Range;
import dev.plotify.XYSeries;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GridWorkerTest {
    @Test void delayedDisplayCannotLoseAClockFailureToTheNextTick() throws Exception {
        var queue = new LinkedBlockingQueue<Runnable>();
        var received = new AtomicReference<GridWorker.Frame>();
        var failure = new IllegalStateException("Recording closed");
        var calls = new AtomicInteger();
        var retried = new CountDownLatch(1);
        Range window = new Range(0, 10);
        try (var worker = new GridWorker(queue::add, received::set)) {
            worker.schedule(List.of(), window, now -> {
                if (calls.incrementAndGet() == 1) throw failure;
                retried.countDown();
                return window;
            }, 1_000_000);
            Runnable notify = queue.poll(2, TimeUnit.SECONDS);
            assertNotNull(notify);
            // Hold the pending UI callback across several scheduled ticks.
            assertFalse(retried.await(100, TimeUnit.MILLISECONDS));
            notify.run();
            assertSame(failure, received.get().error());
            worker.schedule(List.of(), window, null, 0);
            queue.poll(2, TimeUnit.SECONDS).run();
            assertNull(received.get().error());
        }
    }

    @Test void completedLoadsAreIgnoredAfterReplacementAndDisposal() throws Exception {
        var queue = new LinkedBlockingQueue<Runnable>();
        var delivered = new AtomicInteger();
        Runnable afterDispose;
        try (var worker = new GridWorker(queue::add, frame -> fail())) {
            worker.load(List::of, (views, error) -> fail("Replaced request"));
            Runnable stale = queue.poll(2, TimeUnit.SECONDS);
            worker.load(List::of, (views, error) -> delivered.incrementAndGet());
            stale.run();
            queue.poll(2, TimeUnit.SECONDS).run();
            worker.load(() -> { throw new IllegalStateException(); }, (views, error) -> fail("Disposed"));
            afterDispose = queue.poll(2, TimeUnit.SECONDS);
        }
        queue.forEach(Runnable::run);
        afterDispose.run();
        assertEquals(1, delivered.get());
    }

    @Test void delayedDisplayGetsOnlyTheLatestFrameAndDisposalStopsTheThread() throws Exception {
        var queue = new LinkedBlockingQueue<Runnable>();
        var received = new AtomicReference<GridWorker.Frame>();
        var workerThread = new AtomicReference<Thread>();
        var count = new AtomicInteger();
        var prepared = new CountDownLatch(10);
        var input = XYSeries.regular("a", 0, 1, new double[4096]).view();
        var projection = new GridWorker.Projection(input, new Range(-1, 1), 0, 0, 80, 60);
        try (var worker = new GridWorker(queue::add, received::set)) {
            worker.schedule(List.of(projection), new Range(0, 10), now -> {
                workerThread.set(Thread.currentThread());
                int i = count.incrementAndGet();
                prepared.countDown();
                return new Range(i, i + 10);
            }, 3_000_000);
            // Deliberately leave the display queue undrained for at least ten frames.
            assertTrue(prepared.await(3, TimeUnit.SECONDS));
            assertNotSame(Thread.currentThread(), workerThread.get());
            assertEquals(1, queue.size());
            queue.remove().run();
            assertTrue(received.get().window().min() >= 9);
            assertEquals("0.00", received.get().traces().get(0).value());
            assertFalse(received.get().traces().get(0).lines().isEmpty());
        }
        workerThread.get().join(2000);
        assertFalse(workerThread.get().isAlive());
        var last = received.get();
        queue.forEach(Runnable::run);
        assertSame(last, received.get());
    }

    @Test void cancellationAndClippingDoNotBridgeMissingValues() throws Exception {
        var queue = new LinkedBlockingQueue<Runnable>();
        var received = new AtomicReference<GridWorker.Frame>();
        var input = XYSeries.regular("a", 0, 10, 4, 8, Double.NaN, 5, 6, 12).view();
        var p = new GridWorker.Projection(input, new Range(0, 10), 0, 0, 40, 100);
        try (var worker = new GridWorker(queue::add, received::set)) {
            worker.schedule(List.of(p), new Range(0, 50), null, 0);
            Runnable callback = queue.poll(2, TimeUnit.SECONDS);
            worker.cancelFrames();
            assertNotNull(callback);
            callback.run();
            assertNull(received.get());
            worker.schedule(List.of(p), new Range(0, 40), null, 0);
            queue.poll(2, TimeUnit.SECONDS).run();
            var trace = received.get().traces().get(0);
            assertEquals("6.00", trace.value());
            assertEquals(2, trace.lines().size());
            assertArrayEquals(new int[]{0, 60, 10, 20}, trace.lines().get(0));
            assertArrayEquals(new int[]{30, 50, 40, 40}, trace.lines().get(1));
        }
    }

    @Test void stylesAreImmutableAndRejectInvalidInput() {
        var original = ChartStyle.dark();
        var styled = original.withPalette(0x000001, 0xabcdef).withSeriesColor("Heat", 0x123456)
                .withGridLines(false).withChrome(false, false, false).withLineWidth(3);
        assertTrue(original.palette().isEmpty());
        assertTrue(original.gridLines());
        assertEquals(0x123456, styled.seriesColors().get("Heat"));
        assertFalse(styled.gridLines());
        assertThrows(UnsupportedOperationException.class, () -> styled.palette().add(0));
        assertThrows(IllegalArgumentException.class, () -> styled.withBackground(-1));
        assertThrows(IllegalArgumentException.class, () -> styled.withLineWidth(-1));
    }

    @Test void aSubpixelPanKeepsInteriorPeaksInTheSameBuckets() {
        var source = XYSeries.generate("noise", 0, 10, 20_000, i -> Math.sin(i * 11)).view();
        var projection = new GridWorker.Projection(source, new Range(-1, 1), 0, 0, 150, 100, 16);
        var format = new java.text.DecimalFormat("0.00");
        int[] a = projection.project(new Range(40000, 100000), format).lines().get(0);
        int[] b = projection.project(new Range(40100, 100100), format).lines().get(0);
        int matched = 0;
        for (int i = 0, j = 0; i < a.length && j < b.length; i += 2) {
            if (a[i] < 32 || a[i] > 2368) continue;
            while (j < b.length && b[j] < a[i] - 4) j += 2;
            assertTrue(j < b.length);
            assertEquals(a[i] - 4, b[j]);
            assertEquals(a[i+1], b[j+1]);
            j += 2;
            matched++;
        }
        assertTrue(matched > 250);
    }
}
