package dev.plotify.demo;

import dev.plotify.Range;
import dev.plotify.ChartFilter;
import dev.plotify.swt.ChartStyle;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "plotify.swtTests", matches = "true")
class ReplayPanelTest {
    @Test void timerScrubStepChannelToggleAndResume() throws InterruptedException {
        Display d = new Display();
        try {
            Shell shell = new Shell(d);
            var replay = new MessageReplay();
            ReplayPanel panel = new ReplayPanel(shell, replay);
            shell.setSize(1180, 780);
            shell.open();
            await(d, () -> panel.position.getSelection() > 1200 && panel.plot.getSeries().size() == 40);
            assertTrue(panel.position.getSelection() > 1200);
            assertEquals(40, panel.plot.getSeries().size());
            panel.play.notifyListeners(SWT.Selection, new Event());
            assertFalse(replay.timeline.playing());
            var paused = panel.plot.getVisibleRange();
            pump(d, 140);
            assertEquals(paused, panel.plot.getVisibleRange());

            panel.position.setSelection(4500);
            panel.position.notifyListeners(SWT.Selection, new Event());
            assertEquals(new Range(40000, 45000), panel.plot.getVisibleRange());
            click(shell, "+10 ms");
            assertEquals(45010, panel.plot.getVisibleRange().max());
            click(shell, "−10 ms");
            assertEquals(45000, panel.plot.getVisibleRange().max());
            assertEquals(40, panel.plot.getSeries().size());
            Event click = new Event();
            click.x = 40;
            click.y = 25;
            click.button = 1;
            panel.plot.notifyListeners(SWT.MouseDoubleClick, click);
            assertEquals(0, panel.plot.getFocusedPlot());
            pump(d, 90);
            click(shell, "Back to grid");
            assertEquals(-1, panel.plot.getFocusedPlot());
            panel.plot.setChartStyle(ChartStyle.light().withPalette(0x128768).withGridLines(false));
            panel.setFilter(ChartFilter.all().withSeries("MSG 01", "MSG 39"));
            await(d, () -> panel.plot.getSeries().size() == 2);
            assertEquals(2, panel.plot.getSeries().size());
            assertEquals("MSG 39", panel.plot.getSeries().get(1).source().name());
            click(shell, "All 40");
            await(d, () -> panel.plot.getSeries().size() == 40);
            assertEquals(40, panel.plot.getSeries().size());
            assertEquals(new Range(40000, 45000), panel.plot.getVisibleRange());
            double anchor = panel.plot.getVisibleRange().at(.25);
            panel.plot.zoomAt(.25, .5);
            assertEquals(anchor, panel.plot.getVisibleRange().at(.25), .00001);
            assertEquals(2500, panel.plot.getVisibleRange().span());
            var zoomed = panel.plot.getVisibleRange();
            Event back = new Event();
            back.stateMask = SWT.ALT;
            back.keyCode = SWT.ARROW_LEFT;
            panel.plot.notifyListeners(SWT.KeyDown, back);
            assertEquals(new Range(40000, 45000), panel.plot.getVisibleRange());
            Event forward = new Event();
            forward.stateMask = SWT.ALT;
            forward.keyCode = SWT.ARROW_RIGHT;
            panel.plot.notifyListeners(SWT.KeyDown, forward);
            assertEquals(zoomed, panel.plot.getVisibleRange());
            double resumeFrom = panel.plot.getVisibleRange().max();
            boolean enabled = panel.plot.setOpenGlEnabled(true);
            if (enabled) {
                var surface = panel.plot.getChildren()[0];
                boolean[] painted = {false};
                surface.addPaintListener(e -> painted[0] = true);
                surface.redraw();
                await(d, () -> painted[0]);
                assertTrue(panel.plot.getRenderer().startsWith("OpenGL"));
            } else {
                assertNotNull(panel.plot.getOpenGlFailure());
            }
            assertFalse(panel.plot.setOpenGlEnabled(false));
            assertEquals("SWT", panel.plot.getRenderer());
            panel.play.notifyListeners(SWT.Selection, new Event());
            await(d, () -> panel.plot.getVisibleRange().max() > resumeFrom);
            assertTrue(panel.plot.getVisibleRange().max() > resumeFrom);
            await(d, () -> panel.plot.getChildren().length == 0);
            shell.dispose();
            pump(d, 90);
        } finally {
            d.dispose();
        }
    }

    private static void click(Shell shell, String label) {
        for (var row : shell.getChildren()) if (row instanceof Composite c) {
            for (var item : c.getChildren()) if (item instanceof Button b && b.getText().equals(label)) {
                b.notifyListeners(SWT.Selection, new Event());
                return;
            }
        }
        fail("No control " + label);
    }

    private static void await(Display display, java.util.function.BooleanSupplier ready) throws InterruptedException {
        long end = System.nanoTime() + 5_000_000_000L;
        while (!ready.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "No replay update within 5 seconds");
            if (!display.readAndDispatch()) Thread.sleep(1);
        }
    }

    private static void pump(Display display, int millis) throws InterruptedException {
        long until = System.nanoTime() + millis * 1_000_000L;
        while (System.nanoTime() < until) {
            if (!display.readAndDispatch()) Thread.sleep(1);
        }
    }
}
