package dev.plotify;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiveBufferTest {
    @Test void boundedRingRetainsTimeGapsAndIndependentCaptures() {
        var input = new LiveBuffer(List.of("A", "B"), 10_000, 10, 4);
        assertThrows(IllegalStateException.class, () -> input.snapshot().replayClock());
        double[] frame = new double[2];
        for (int i = 0; i < 7; i++) {
            frame[0] = i;
            frame[1] = i == 4 ? Double.NaN : -i;
            input.append(frame);
        }
        var copy = input.snapshot();
        assertEquals(7, copy.totalFrames());
        assertEquals(4, input.size());
        assertEquals(10030, copy.firstMillis());
        assertEquals(10060, copy.lastMillis());
        assertEquals(10050, input.snapshot(2).firstMillis());
        assertEquals(new Range(10030, 10060), copy.replayClock().windowForFrame(3, 30));
        for (int i = 0; i < 6; i++) input.append(99, -99);
        var a = copy.chart().series().get(0);
        var b = copy.chart().series().get(1).view();
        assertEquals(3, a.y(0));
        assertEquals(6, a.y(3));
        assertEquals(3, b.size());
        assertFalse(b.connected(0, 1));
        assertEquals(-6, b.y(2));
        assertEquals(99, input.snapshot().chart().series().get(0).y(0));
    }

    @Test void invalidPacketsDoNotOverwritePreviousFrames() {
        var buffer = new LiveBuffer(List.of("A", "B"), 0, 10, 1);
        buffer.append(2, 4);
        assertThrows(IllegalArgumentException.class, () -> buffer.append(1));
        assertThrows(IllegalArgumentException.class, () -> buffer.append(0, Double.NEGATIVE_INFINITY));
        assertEquals(1, buffer.frameCount());
        assertEquals(2, buffer.snapshot().chart().series().get(0).y(0));
        assertThrows(IllegalArgumentException.class, () -> new LiveBuffer(List.of("A", "A"), 0, 10, 10));
        assertThrows(IllegalArgumentException.class, () -> new LiveBuffer(List.of("A"), 0, 0, 10));
    }

    @Test void allChannelsShareOneFrameDuringConcurrentAcquisition() {
        var input = new LiveBuffer(List.of("A", "B"), 0, 10, 127);
        var producer = CompletableFuture.runAsync(() -> {
            for (int i = 0; i < 30_000; i++) input.append(i, -i);
        });
        do {
            var copy = input.snapshot();
            var a = copy.chart().series().get(0);
            var b = copy.chart().series().get(1);
            for (int i = 0; i < copy.size(); i++) {
                assertEquals(a.x(i) / 10, a.y(i));
                assertEquals(a.y(i), -b.y(i), 0);
            }
        } while (!producer.isDone());
        producer.join();
        assertEquals(30_000, input.frameCount());
        assertEquals(127, input.size());
    }
}
