package dev.plotify.demo;

import dev.plotify.Chart;
import dev.plotify.ChartFilter;
import dev.plotify.LiveBuffer;
import dev.plotify.Range;
import dev.plotify.ReplayClock;
import dev.plotify.XYSeries;
import dev.plotify.swt.ChartStyle;
import dev.plotify.swt.FilterDialog;
import dev.plotify.swt.TimeSeriesGrid;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Scale;
import org.eclipse.swt.widgets.Shell;

import static dev.plotify.demo.MessageReplay.*;

/** Live acquisition, looping replay and a static snapshot on the same reusable grid. */
public final class DataModesDemo {
    enum Mode { LIVE, REPLAY, STATIC }
    private record Recording(Chart chart, ReplayClock clock, int count, long first, String name) {}
    private final Recording example;
    private Recording recording;
    private final Shell shell;
    final TimeSeriesGrid grid;
    final LiveBuffer buffer;
    private final Button[] tabs = new Button[3];
    private final Composite[] pages = new Composite[3];
    private final Composite footer;
    private final StackLayout stack = new StackLayout();
    private final Label status, liveStats, replayTime, staticStats;
    private final Button hold, capture, play, back;
    private final Scale timeline;
    private final Combo duration, speed;
    private ChartFilter filter = ChartFilter.all();
    private Mode mode;
    private int frame;
    private int window = 5000;
    private boolean capturing;
    private final ScheduledExecutorService receiver = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Simulated device · 100 Hz");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean impulse = new AtomicBoolean();
    private final double[] readings = new double[CHANNELS];
    private final SplittableRandom random = new SplittableRandom();
    private int pulse;
    private long nextLabel;

    public static void main(String[] args) {
        var replay = new MessageReplay();
        Display d = new Display();
        try {
            Shell shell = new Shell(d);
            shell.setText("Plotify  ·  Live, Replay und statische Daten");
            new DataModesDemo(shell, replay);
            var screen = d.getPrimaryMonitor().getClientArea();
            shell.setMinimumSize(940, 620);
            shell.setSize(Math.min(1760, screen.width - 50), Math.min(1020, screen.height - 70));
            shell.open();
            while (!shell.isDisposed()) if (!d.readAndDispatch()) d.sleep();
        } finally {
            d.dispose();
        }
    }

    DataModesDemo(Shell shell, MessageReplay replay) {
        this.shell = shell;
        recording = example = new Recording(replay.chart, replay.timeline, FRAME_COUNT, 0, "Beispiel · 5 min");
        buffer = new LiveBuffer(replay.chart.series().stream().map(XYSeries::name).toList(), 0, PERIOD_MS, 6001);
        GridLayout layout = new GridLayout();
        layout.marginWidth = layout.marginHeight = layout.verticalSpacing = 0;
        shell.setLayout(layout);
        Composite header = row(shell, 10);
        header.setLayoutData(fill());
        tabs[0] = action(header, "Live", SWT.TOGGLE, () -> switchTo(Mode.LIVE));
        tabs[1] = action(header, "Replay", SWT.TOGGLE, () -> switchTo(Mode.REPLAY));
        tabs[2] = action(header, "Statisch", SWT.TOGGLE, () -> switchTo(Mode.STATIC));
        status = label(header, "");
        status.setLayoutData(fill());

        grid = new TimeSeriesGrid(shell, SWT.NONE);
        grid.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        Button reverse = new Button(header, SWT.CHECK);
        reverse.setText("← Reset");
        reverse.setLayoutData(new GridData(92, SWT.DEFAULT));
        reverse.setToolTipText("Von rechts nach links ziehen, um die gesamte Ansicht wiederherzustellen");
        reverse.setSelection(true);
        grid.setReverseDragResetsZoom(true);
        reverse.addListener(SWT.Selection, e -> grid.setReverseDragResetsZoom(reverse.getSelection()));
        Button gpu = new Button(header, SWT.CHECK);
        gpu.setText("GPU");
        gpu.setLayoutData(new GridData(65, SWT.DEFAULT));
        gpu.setSelection(grid.getRenderer().startsWith("OpenGL"));
        gpu.setToolTipText(grid.getRenderer());
        gpu.addListener(SWT.Selection, e -> {
            gpu.setSelection(grid.setOpenGlEnabled(gpu.getSelection()));
            gpu.setToolTipText(grid.getOpenGlFailure() == null ? grid.getRenderer() : grid.getOpenGlFailure());
        });
        Combo theme = choices(header, "System", "Hell", "Dunkel");
        theme.addListener(SWT.Selection, e -> grid.setChartStyle(switch (theme.getSelectionIndex()) {
            case 1 -> ChartStyle.light();
            case 2 -> ChartStyle.dark();
            default -> ChartStyle.system();
        }));
        back = button(header, "Alle Plots", () -> grid.focusPlot(-1));
        back.setEnabled(false);
        button(header, "Filter…", this::filters);
        button(header, "7M", () -> LargeSeriesDemo.open(shell, grid.getChartStyle(), gpu.getSelection(), reverse.getSelection()));

        footer = new Composite(shell, SWT.NONE);
        footer.setLayout(stack);
        footer.setLayoutData(fill());
        Composite live = pages[0] = row(footer, 6);
        hold = button(live, "Anhalten", this::toggleLive);
        hold.setLayoutData(new GridData(108, SWT.DEFAULT));
        button(live, "Impuls", () -> impulse.set(true)).setToolTipText("Impuls auf allen 40 Kanälen auslösen");
        capture = button(live, "Puffer übernehmen", this::capture);
        capture.setEnabled(false);
        capture.setToolTipText("Bis zu 60 Sekunden als statische Aufnahme und für Replay übernehmen");
        liveStats = label(live, "");
        liveStats.setLayoutData(fill());
        label(live, "Zeitfenster");
        duration = choices(live, "5 s", "10 s", "30 s", "60 s");
        duration.setLayoutData(new GridData(104, SWT.DEFAULT));
        duration.addListener(SWT.Selection, e -> {
            int index = duration.getSelectionIndex();
            if (index >= 0 && index < 4) window = new int[]{5000, 10000, 30000, 60000}[index];
            follow();
        });

        Composite controls = pages[1] = row(footer, 8);
        play = button(controls, "Pause", () -> playing(!grid.isPlaying()));
        play.setLayoutData(new GridData(94, SWT.DEFAULT));
        button(controls, "−10 ms", () -> seek(frame - 1));
        button(controls, "+10 ms", () -> seek(frame + 1));
        replayTime = label(controls, "");
        replayTime.setLayoutData(new GridData(170, SWT.DEFAULT));
        timeline = new Scale(controls, SWT.HORIZONTAL);
        timeline.setLayoutData(fill());
        timeline.addListener(SWT.Selection, e -> seek(timeline.getSelection()));
        label(controls, "Tempo");
        speed = choices(controls, "0,25×", "0,5×", "1×", "2×", "4×");
        speed.select(2);
        speed.addListener(SWT.Selection, e -> setSpeed());
        button(controls, "Beispieldaten", this::restoreExample);

        Composite still = pages[2] = row(footer, 4);
        button(still, "Alles anzeigen", grid::fitToData);
        button(still, "Als Replay", () -> switchTo(Mode.REPLAY));
        staticStats = label(still, "");
        staticStats.setLayoutData(fill());
        button(still, "Beispieldaten", this::restoreExample);

        grid.addListener(SWT.DefaultSelection, e -> back.setEnabled(grid.getFocusedPlot() >= 0));
        grid.addListener(SWT.Modify, e -> {
            if (e.data instanceof RuntimeException error) {
                status.setText(error.getMessage());
                return;
            }
            back.setEnabled(false);
            if (mode == Mode.STATIC) {
                grid.fitToData();
                showStaticCount();
            } else if (mode == Mode.REPLAY) {
                timeline.setMaximum(recording.count - 1);
                seek(Math.min(recording.count / 3, 500));
                playing(true);
            }
        });
        grid.addListener(SWT.Selection, e -> {
            if (!(e.data instanceof Range range)) {
                status.setText("Fehler bei der Anzeige");
                return;
            }
            if (mode == Mode.LIVE) {
                if (!grid.isFollowing()) held();
                else showLiveStats();
            } else if (mode == Mode.REPLAY) {
                frame = Math.max(0, Math.min(recording.count - 1,
                        (int) Math.round((range.max() - recording.first) / PERIOD_MS)));
                if (e.detail == SWT.DRAG) {
                    recording.clock.play(false, System.nanoTime());
                    play.setText("Start");
                }
                updateTimeline();
            } else showStaticCount();
        });
        shell.addDisposeListener(e -> receiver.shutdownNow());
        receiver.scheduleAtFixedRate(this::receive, 0, PERIOD_MS, TimeUnit.MILLISECONDS);
        switchTo(Mode.LIVE);
    }

    // Replace this callback with the actual receiver. No UI access on the acquisition thread.
    private void receive() {
        double seconds = buffer.frameCount() * .01;
        if (impulse.getAndSet(false)) pulse = 24;
        for (int i = 0; i < readings.length; i++) {
            double phase = seconds * (1.7 + .13 * i) + .71 * i;
            double signal = switch (i % 4) {
                case 0 -> 9 * Math.sin(phase) + 2 * Math.cos(5 * phase);
                case 1 -> 7 * Math.tanh(5 * Math.sin(phase)) + 2 * Math.sin(3 * phase);
                case 2 -> 8 * Math.asin(Math.sin(phase)) + 1.5 * Math.sin(9 * phase);
                default -> 17 * Math.exp(-5 * Math.abs(Math.sin(phase))) - 5;
            };
            readings[i] = 23 + 15 * (i % 5) + signal + random.nextDouble(-.5, .5)
                    + (pulse > 0 ? 23 * Math.sin(Math.PI * pulse / 24) : 0);
        }
        if (pulse > 0) pulse--;
        buffer.append(readings);
    }

    private void switchTo(Mode next) {
        grid.pause();
        recording.clock.play(false, System.nanoTime());
        mode = next;
        for (int i = 0; i < tabs.length; i++) tabs[i].setSelection(i == mode.ordinal());
        stack.topControl = pages[mode.ordinal()];
        footer.layout(true);
        back.setEnabled(false);
        grid.setTimeZoomOnly(mode == Mode.LIVE);
        if (mode == Mode.LIVE) follow();
        else {
            status.setText(recording.name + (mode == Mode.REPLAY ? "    ·    Wiedergabe" : "    ·    Rechteckzoom"));
            grid.setSeries(java.util.List.of());
            grid.setFilter(recording.chart, filter);
        }
    }

    private void follow() {
        hold.setText("Anhalten");
        status.setText("Simulation    ·    40 Kanäle alle 10 ms    ·    Zeitzoom");
        grid.follow(buffer, window, 30, filter);
        nextLabel = 0;
        back.setEnabled(false);
    }

    private void showLiveStats() {
        long now = System.nanoTime();
        if (now < nextLabel) return;
        nextLabel = now + 150_000_000;
        capture.setEnabled(!capturing && buffer.size() > 1);
        liveStats.setText(String.format(Locale.GERMANY, "%,d Werte empfangen    ·    Puffer %.1f / 60 s",
                buffer.frameCount() * CHANNELS, (buffer.size() - 1) * .01));
    }

    private void toggleLive() {
        if (grid.isFollowing()) {
            grid.pause();
            held();
        } else {
            int span = Math.max(PERIOD_MS, (int) Math.round(grid.getVisibleRange().span()));
            if (span != window) {
                window = span;
                if (duration.getItemCount() > 4) duration.remove(4);
                duration.add(String.format(Locale.GERMANY, "%.3f s", span / 1000.0));
                duration.select(4);
            }
            int focus = grid.getFocusedPlot();
            follow();
            if (focus >= 0 && focus < grid.getSeries().size()) grid.focusPlot(focus);
        }
    }

    private void held() {
        hold.setText("Live folgen");
        status.setText("Ansicht angehalten    ·    Erfassung läuft weiter");
        liveStats.setText(String.format(Locale.GERMANY, "Ausgewählt  %.3f s    ·    Nur Zeitzoom", grid.getVisibleRange().span() / 1000));
    }

    private void capture() {
        if (capturing || buffer.size() < 2) return;
        capturing = true;
        capture.setEnabled(false);
        Display display = shell.getDisplay();
        CompletableFuture.supplyAsync(buffer::snapshot).whenComplete((snapshot, failure) -> {
            try {
                display.asyncExec(() -> {
                    if (shell.isDisposed()) return;
                    capturing = false;
                    capture.setEnabled(true);
                    if (failure != null) {
                        status.setText("Aufnahme fehlgeschlagen");
                        return;
                    }
                    if (mode != Mode.LIVE) return;
                    recording = new Recording(snapshot.chart(), snapshot.replayClock(), snapshot.size(),
                            snapshot.firstMillis(), "Live-Aufnahme · " + clock((snapshot.size() - 1L) * PERIOD_MS));
                    filter = ChartFilter.all();
                    switchTo(Mode.STATIC);
                });
            } catch (SWTException ex) {
                if (ex.code != SWT.ERROR_DEVICE_DISPOSED) throw ex;
            }
        });
    }

    private void restoreExample() {
        recording.clock.play(false, System.nanoTime());
        recording = example;
        filter = ChartFilter.all();
        switchTo(mode);
    }

    private void filters() {
        new FilterDialog(grid, mode == Mode.LIVE ? example.chart : recording.chart, filter, next -> {
            filter = next;
            switchTo(mode);
        }).open();
    }

    private int replayWindow() { return Math.min(5000, (recording.count - 1) * PERIOD_MS); }

    private void setSpeed() {
        recording.clock.speed(new double[]{.25, .5, 1, 2, 4}[speed.getSelectionIndex()], System.nanoTime());
    }

    private void playing(boolean enabled) {
        grid.pause();
        long now = System.nanoTime();
        recording.clock.play(false, now);
        recording.clock.seek(frame, now);
        play.setText(enabled ? "Pause" : "Start");
        if (enabled) {
            setSpeed();
            recording.clock.play(true, System.nanoTime());
            ReplayClock clock = recording.clock;
            int span = replayWindow();
            grid.setPlaybackWindow(clock.windowForFrame(frame, span));
            grid.playAtRate(t -> clock.windowAt(t, span), 30);
        }
    }

    private void seek(int target) {
        playing(false);
        frame = Math.max(0, Math.min(recording.count - 1, target));
        grid.setPlaybackWindow(recording.clock.windowForFrame(frame, replayWindow()));
        updateTimeline();
    }

    private void updateTimeline() {
        timeline.setSelection(frame);
        replayTime.setText(clock((long) frame * PERIOD_MS) + " / " + clock((recording.count - 1L) * PERIOD_MS));
    }

    private void showStaticCount() {
        long count = 0;
        for (var v : grid.getSeries()) count += v.window(grid.getVisibleRange()).size();
        staticStats.setText(String.format(Locale.GERMANY, "%,d Werte im Ausschnitt    ·    Mit links ein Rechteck aufziehen", count));
    }

    private static GridData fill() { return new GridData(SWT.FILL, SWT.CENTER, true, false); }

    private static Composite row(Composite parent, int count) {
        Composite row = new Composite(parent, SWT.NONE);
        var layout = new GridLayout(count, false);
        layout.marginWidth = 12;
        layout.marginHeight = 7;
        layout.horizontalSpacing = 9;
        row.setLayout(layout);
        return row;
    }

    private static Label label(Composite row, String text) {
        Label label = new Label(row, SWT.NONE);
        label.setText(text);
        return label;
    }

    private static Button button(Composite row, String text, Runnable onClick) {
        return action(row, text, SWT.PUSH, onClick);
    }

    private static Button action(Composite row, String text, int style, Runnable onClick) {
        Button b = new Button(row, style);
        b.setText(text);
        b.addListener(SWT.Selection, e -> onClick.run());
        return b;
    }

    private static Combo choices(Composite row, String... options) {
        Combo combo = new Combo(row, SWT.READ_ONLY);
        combo.setItems(options);
        combo.select(0);
        return combo;
    }
}
