package dev.plotify.demo;

import dev.plotify.Chart;
import dev.plotify.ChartFactory;
import dev.plotify.ReplayClock;
import dev.plotify.XYSeries;
import java.util.Locale;
import java.util.SplittableRandom;

/** A five-minute recording of 40 simulated message values on a shared 10 ms clock. */
final class MessageReplay {
    static final int CHANNELS = 40;
    static final int PERIOD_MS = 10;
    static final int FRAME_COUNT = 300_000 / PERIOD_MS;

    final Chart chart;
    final ReplayClock timeline = new ReplayClock(0, FRAME_COUNT, PERIOD_MS);

    MessageReplay() {
        XYSeries[] inputs = new XYSeries[CHANNELS];
        for (int id = 0; id < CHANNELS; id++) inputs[id] = simulate(id);
        chart = ChartFactory.createXYLineChart("Message replay", "", "Value", inputs)
                .withXFormatter(ms -> ms < 0 ? "" : clock(Math.round(ms)));
    }

    private static XYSeries simulate(int id) {
        double[] values = new double[FRAME_COUNT];
        SplittableRandom random = new SplittableRandom(78263L + id);
        double center = 79 - 19 * (id % 4) + 2.5 * Math.sin(id * 1.77);
        double phase = id * 1.31;
        double rate = 1 + (id % 9) * .19;
        double drift = 0;
        for (int i = 0; i < values.length; i++) {
            double t = i * (PERIOD_MS / 1000.0);
            double p = rate * t + phase;
            drift = .95 * drift + random.nextDouble(-.47, .47);
            double wave = switch (id % 5) {
                case 0 -> 8 * Math.sin(2.6 * p) + 2 * Math.cos(7 * p);
                case 1 -> (Math.sin(2 * p) >= .35 ? 6 : -4) + 2 * Math.sin(4 * p);
                case 2 -> 9 * (2 * Math.abs(2 * (p / 5 % 1) - 1) - 1);
                case 3 -> 6 * Math.sin(3 * p) * Math.sin(.65 * p) + 2.5 * Math.cos(8 * p);
                default -> 12 * Math.exp(-Math.pow((p % 4 - 2) * 4, 2)) - 3;
            };
            values[i] = Math.max(0, Math.min(100, center + 5.5 * Math.sin(.85 * t + phase) + wave + drift));
        }
        return XYSeries.regular(String.format(Locale.ROOT, "MSG %02d", id + 1), 0, PERIOD_MS, values);
    }

    static String clock(long millis) {
        return two(millis / 60000) + ":" + two(millis / 1000 % 60) + "." + two(millis / 10 % 100);
    }

    private static String two(long n) { return n < 10 ? "0" + n : Long.toString(n); }
}
