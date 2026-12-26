package dev.plotify.demo;

import dev.plotify.ChartFilter;
import dev.plotify.Range;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "plotify.swtTests", matches = "true")
class DataModesDemoTest {
    @Test void liveTimeOnlyThenStaticRectangleAndReplayOfSameCapture() throws Exception {
        Display d = new Display();
        try {
            Shell shell = new Shell(d, SWT.NO_TRIM);
            var app = new DataModesDemo(shell, new MessageReplay());
            var grid = app.grid;
            shell.setSize(1380, 810);
            shell.open();
            await(d, () -> grid.isFollowing() && grid.getSeries().get(0).size() > 25);
            assertEquals(40, grid.getSeries().size());
            assertTrue(grid.isTimeZoomOnly());
            grid.focusPlot(0);
            awaitPaint(d, grid);
            Range y = grid.getVisibleYRange(0);
            mouse(grid, SWT.MouseDown, 350, 130);
            mouse(grid, SWT.MouseMove, 970, 410);
            mouse(grid, SWT.MouseUp, 970, 410);
            assertFalse(grid.isFollowing());
            assertEquals(y, grid.getVisibleYRange(0));
            Range interval = grid.getVisibleRange();
            assertTrue(interval.span() < 5000 && interval.span() > 0);
            grid.zoomYAt(0, .5, .25);
            assertEquals(y, grid.getVisibleYRange(0));
            long received = app.buffer.frameCount();
            await(d, () -> app.buffer.frameCount() > received + 3);
            assertEquals(interval, grid.getVisibleRange());

            click(shell, "Live folgen");
            await(d, () -> grid.isFollowing() && grid.getVisibleRange().max() > 0);
            assertEquals(Math.round(interval.span()), grid.getVisibleRange().span());
            assertEquals(0, grid.getFocusedPlot());
            click(shell, "Puffer übernehmen");
            await(d, () -> !grid.isTimeZoomOnly() && !grid.getSeries().isEmpty() && !grid.isPlaying());
            var captured = grid.getSeries().get(0).source();
            assertTrue(captured.size() > 25);
            grid.focusPlot(0);
            awaitPaint(d, grid);
            Range staticY = grid.getVisibleYRange(0);
            mouse(grid, SWT.MouseDown, 350, 130);
            mouse(grid, SWT.MouseMove, 970, 410);
            mouse(grid, SWT.MouseUp, 970, 410);
            assertTrue(grid.getVisibleYRange(0).span() < staticY.span());
            click(shell, "Als Replay");
            await(d, () -> grid.isPlaying() && !grid.isFollowing());
            assertSame(captured, grid.getSeries().get(0).source());
            double position = grid.getVisibleRange().max();
            await(d, () -> grid.getVisibleRange().max() != position);
            click(shell, "Live");
            await(d, () -> grid.isFollowing() && grid.getVisibleRange().max() > 0);
            grid.follow(app.buffer, 200, 30, ChartFilter.all().withSeries("MSG 20"));
            await(d, () -> grid.getSeries().size() == 1 && grid.getSeries().get(0).size() == 21);
            assertEquals("MSG 20", grid.getSeries().get(0).source().name());
            shell.dispose();
            assertTrue(grid.isDisposed());
        } finally { d.dispose(); }
    }

    private static void mouse(Control c, int type, int x, int y) {
        Event e = new Event();
        e.x = x;
        e.y = y;
        e.button = 1;
        if (type == SWT.MouseMove) e.stateMask = SWT.BUTTON1;
        c.notifyListeners(type, e);
    }

    private static void click(Composite root, String text) {
        Button b = find(root, text);
        assertNotNull(b, text);
        assertTrue(b.isEnabled(), text);
        b.notifyListeners(SWT.Selection, new Event());
    }

    private static Button find(Composite root, String text) {
        for (Control c : root.getChildren()) {
            if (c instanceof Button b && b.getText().equals(text) && b.isVisible()) return b;
            if (c instanceof Composite group) {
                Button b = find(group, text);
                if (b != null) return b;
            }
        }
        return null;
    }

    private static void awaitPaint(Display d, Composite grid) throws Exception {
        Control surface = grid.getChildren().length == 0 ? grid : grid.getChildren()[0];
        boolean[] painted = {false};
        surface.addPaintListener(e -> painted[0] = true);
        surface.redraw();
        await(d, () -> painted[0]);
    }

    private static void await(Display d, BooleanSupplier done) throws InterruptedException {
        long timeout = System.nanoTime() + 15_000_000_000L;
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < timeout, "No mode update");
            if (!d.readAndDispatch()) Thread.sleep(1);
        }
    }
}
