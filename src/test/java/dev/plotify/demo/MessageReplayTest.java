package dev.plotify.demo;

import dev.plotify.Range;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MessageReplayTest {
    @Test void allFortyChannelsContainEveryTenMillisecondFrame() {
        var replay = new MessageReplay();
        assertEquals(40, replay.chart.series().size());
        for (var series : replay.chart.series()) {
            assertEquals(30_000, series.size());
            assertEquals(0, series.x(0));
            assertEquals(10, series.x(1));
            assertEquals(299_990, series.x(series.size() - 1));
            var selected = series.view().window(replay.timeline.windowForFrame(1245, 10000));
            assertEquals(1001, selected.size());
            assertEquals(series.y(1245), selected.y(1000));
            Range levels = selected.yBounds();
            for (int i = 0; i < selected.size(); i++) assertTrue(levels.contains(selected.y(i)));
        }
        assertEquals("00:12.45", MessageReplay.clock(12450));
    }

    @Test void delayedUiTicksSpeedChangesPauseAndLoopRespectTheRecordingClock() {
        var replay = new dev.plotify.ReplayClock(0, 30_000, 10);
        replay.play(true, 0);
        assertEquals(0, replay.frameAt(9_999_999));
        assertEquals(1, replay.frameAt(10_000_000));
        assertEquals(100, replay.frameAt(1_000_000_000));
        replay.speed(2, 1_000_000_000L);
        assertEquals(300, replay.frameAt(2_000_000_000L));
        replay.play(false, 2_000_000_000L);
        assertEquals(300, replay.frameAt(10_000_000_000L));
        replay.seek(29_999, 10_000_000_000L);
        replay.play(true, 10_000_000_000L);
        assertEquals(0, replay.frameAt(10_005_000_000L));
        assertEquals(3, replay.frameAt(10_020_000_000L));
    }
}
