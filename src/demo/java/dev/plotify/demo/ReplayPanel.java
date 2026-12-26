package dev.plotify.demo;

import dev.plotify.ChartFilter;
import dev.plotify.Range;
import dev.plotify.swt.FilterDialog;
import dev.plotify.swt.ChartStyle;
import dev.plotify.swt.TimeSeriesGrid;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Scale;

import static dev.plotify.demo.MessageReplay.*;

/** One playback clock drives all independent message plots. */
final class ReplayPanel {
    private static final int[] WINDOWS = {2, 5, 10, 30, 60};
    private static final double[] SPEEDS = {.25, .5, 1, 2, 4};
    private final Display display;
    private final MessageReplay replay;
    final TimeSeriesGrid plot;
    final Button play;
    final Scale position;
    private final Label time, summary;
    private final Button back;
    private int window = Boolean.getBoolean("plotify.fastReplay") ? 60 : 5;
    private int current = Math.max(1200, window * 100);
    private ChartFilter filter = ChartFilter.all();

    ReplayPanel(Composite parent, MessageReplay replay) {
        this.replay = replay;
        display = parent.getDisplay();
        GridLayout layout = new GridLayout();
        layout.verticalSpacing = layout.marginHeight = layout.marginWidth = 0;
        parent.setLayout(layout);
        FontData fd = parent.getFont().getFontData()[0];
        fd.setStyle(SWT.BOLD);
        Font bold = new Font(display, fd);

        Composite header = strip(parent, 8);
        Label title = label(header, "Message replay");
        title.setFont(bold);
        summary = label(header, "");
        summary.setToolTipText("Left drag to zoom, right drag to pan, middle click to fit.\n"
                + "Wheel for time, Ctrl + wheel for values, Shift + wheel for both.\n"
                + "Alt + Left / Right for history. Drag the overview or its handles.");
        summary.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        Button gpu = new Button(header, SWT.CHECK);
        gpu.setText("GPU");
        Combo style = combo(header, "System", "Light", "Dark", "High contrast");
        style.select(0);
        style.setToolTipText("Plot appearance");
        back = button(header, "Back to grid", this::restoreGrid);
        back.setEnabled(false);
        button(header, "Filters…", this::openFilters);
        button(header, "All 40", () -> setFilter(ChartFilter.all()));

        plot = new TimeSeriesGrid(parent, SWT.NONE);
        button(header, "7M", () -> LargeSeriesDemo.open(parent.getShell(), plot.getChartStyle(), gpu.getSelection()))
                .setToolTipText("Open the seven-million-point zoom test");
        Runnable rendererStatus = () -> {
            gpu.setSelection(plot.getRenderer().startsWith("OpenGL"));
            String reason = plot.getOpenGlFailure();
            gpu.setToolTipText(reason == null ? plot.getRenderer() : "Using SWT. " + reason);
        };
        rendererStatus.run();
        gpu.addListener(SWT.Selection, e -> {
            plot.setOpenGlEnabled(gpu.getSelection());
            rendererStatus.run();
            if (replay.timeline.playing()) playing(true);
        });
        style.addListener(SWT.Selection, e -> plot.setChartStyle(switch (style.getSelectionIndex()) {
            case 1 -> ChartStyle.light();
            case 2 -> ChartStyle.dark();
            case 3 -> ChartStyle.dark().withBackground(0x000000).withLineWidth(2)
                    .withPalette(0x72efff, 0xffd760, 0xb9ff6c, 0xff97e8);
            default -> ChartStyle.system();
        }));
        plot.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        plot.addListener(SWT.DefaultSelection, e -> refreshHeader());
        plot.addListener(SWT.Modify, e -> {
            if (e.data instanceof RuntimeException) summary.setText("Filter failed");
            else refreshHeader();
        });
        plot.addListener(SWT.Selection, e -> {
            if (gpu.getSelection() && plot.getOpenGlFailure() != null) rendererStatus.run();
            if (e.detail == SWT.DRAG) {
                replay.timeline.play(false, System.nanoTime());
                showPaused();
            }
            if (e.data instanceof Range accepted) showTime((int) accepted.max() / PERIOD_MS);
            else {
                playing(false);
                summary.setText("Replay failed");
            }
        });
        plot.addListener(SWT.KeyDown, e -> {
            if (!e.doit || (e.stateMask & SWT.ALT) != 0) return;
            if (e.character == ' ') playing(!replay.timeline.playing());
            if (e.keyCode == SWT.ARROW_RIGHT) step(1);
            if (e.keyCode == SWT.ARROW_LEFT) step(-1);
        });

        Composite controls = strip(parent, 9);
        play = button(controls, "Pause", () -> playing(!replay.timeline.playing()));
        play.setLayoutData(new GridData(84, SWT.DEFAULT));
        button(controls, "−10 ms", () -> step(-1));
        button(controls, "+10 ms", () -> step(1));
        time = label(controls, "");
        time.setFont(bold);
        GC metrics = new GC(time);
        try {
            time.setLayoutData(new GridData(metrics.stringExtent("00:00.00 / 05:00").x + 10, SWT.DEFAULT));
        } finally {
            metrics.dispose();
        }
        position = new Scale(controls, SWT.HORIZONTAL);
        position.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        position.setMaximum(FRAME_COUNT - 1);
        position.setPageIncrement(100);
        position.setToolTipText("Seek the five-minute recording. Seeking pauses playback.");
        position.addListener(SWT.Selection, e -> seek(position.getSelection()));
        label(controls, "Speed");
        Combo speed = combo(controls, "0.25×", "0.5×", "1×", "2×", "4×");
        if (Boolean.getBoolean("plotify.fastReplay")) {
            speed.select(4);
            replay.timeline.speed(4, System.nanoTime());
        }
        speed.addListener(SWT.Selection, e -> replay.timeline.speed(SPEEDS[speed.getSelectionIndex()], System.nanoTime()));
        label(controls, "Window");
        Combo duration = combo(controls, "2 s", "5 s", "10 s", "30 s", "60 s");
        duration.select(window == 60 ? 4 : 1);
        duration.addListener(SWT.Selection, e -> {
            boolean resume = replay.timeline.playing();
            playing(false);
            window = WINDOWS[duration.getSelectionIndex()];
            update(current);
            if (resume) playing(true);
        });
        parent.addDisposeListener(e -> bold.dispose());
        setFilter(filter);
        seek(current);
        playing(true);
    }

    private static Composite strip(Composite parent, int count) {
        Composite row = new Composite(parent, SWT.NONE);
        GridLayout layout = new GridLayout(count, false);
        layout.marginWidth = 14;
        layout.marginHeight = 7;
        layout.horizontalSpacing = 10;
        row.setLayout(layout);
        row.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        return row;
    }

    private static Label label(Composite row, String caption) {
        Label label = new Label(row, SWT.NONE);
        label.setText(caption);
        return label;
    }

    private static Button button(Composite row, String caption, Runnable action) {
        Button button = new Button(row, SWT.PUSH);
        button.setText(caption);
        button.addListener(SWT.Selection, e -> action.run());
        return button;
    }

    private static Combo combo(Composite row, String... options) {
        Combo combo = new Combo(row, SWT.READ_ONLY);
        combo.setItems(options);
        combo.select(2);
        return combo;
    }

    private void showPaused() { play.setText("Play"); }

    private void playing(boolean enabled) {
        plot.pause();
        long now = System.nanoTime();
        replay.timeline.play(enabled, now);
        replay.timeline.seek(current, now);
        play.setText(enabled ? "Pause" : "Play");
        if (enabled) {
            int seconds = window;
            plot.setPlaybackWindow(replay.timeline.windowForFrame(current, seconds * 1000));
            int hz = plot.getRenderer().startsWith("OpenGL") ? 60 : 30;
            plot.playAtRate(nowNanos -> replay.timeline.windowAt(nowNanos, seconds * 1000), hz);
        }
    }

    private void step(int increment) { seek(current + increment); }

    private void seek(int frame) {
        playing(false);
        long now = System.nanoTime();
        replay.timeline.seek(frame, now);
        update(replay.timeline.frameAt(now));
    }

    private void update(int frame) {
        showTime(frame);
        plot.setPlaybackWindow(replay.timeline.windowForFrame(frame, window * 1000));
    }

    private void showTime(int frame) {
        current = Math.max(0, Math.min(FRAME_COUNT - 1, frame));
        time.setText(clock((long) current * PERIOD_MS) + " / 05:00");
        position.setSelection(current);
    }

    private void restoreGrid() { plot.focusPlot(-1); }

    private void openFilters() {
        new FilterDialog(plot, replay.chart, filter, this::setFilter).open();
    }

    void setFilter(ChartFilter selection) {
        filter = selection;
        summary.setText("Filtering…");
        plot.setFilter(replay.chart, selection);
    }

    private void refreshHeader() {
        boolean single = plot.getFocusedPlot() >= 0;
        back.setEnabled(single);
        String action = single ? "Esc to return" : "Double-click a plot to expand";
        summary.setText((single ? 1 : plot.getSeries().size()) + " of 40 plots    ·    Simulated 10 ms    ·    Left drag to zoom    ·    Right drag to pan    ·    " + action);
    }
}
