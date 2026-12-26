package dev.plotify.swt;

import dev.plotify.Range;
import dev.plotify.XYSeries;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "plotify.swtTests", matches = "true")
class GridNavigationTest {
    @Test void linkedTimeIndependentYAndDraggableOverview() throws InterruptedException {
        Display d = new Display();
        try {
            Shell shell = new Shell(d, SWT.NO_TRIM);
            shell.setSize(1012, 520);
            shell.setLayout(new FillLayout());
            TimeSeriesGrid grid = new TimeSeriesGrid(shell, SWT.NONE);
            var series = List.of(XYSeries.generate("A", 0, 1, 1001, i -> i % 101).view(),
                    XYSeries.generate("B", 0, 1, 1001, i -> -i % 101).view());
            grid.setColumns(2);
            grid.setSeries(series);
            Range full = new Range(0, 1000);
            grid.setPlaybackWindow(full);
            shell.open();
            var surface = grid.getChildren().length == 0 ? grid : grid.getChildren()[0];
            boolean[] painted = {false};
            surface.addPaintListener(e -> painted[0] = true);
            surface.redraw();
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (!painted[0]) {
                assertTrue(System.nanoTime() < deadline);
                if (!d.readAndDispatch()) Thread.sleep(1);
            }

            Range first = grid.getVisibleYRange(0), second = grid.getVisibleYRange(1);
            wheel(surface, SWT.CTRL);
            assertEquals(full, grid.getVisibleRange());
            assertEquals(first.span() * .72, grid.getVisibleYRange(0).span(), 1e-8);
            assertEquals(second, grid.getVisibleYRange(1));
            wheel(surface, SWT.SHIFT);
            assertEquals(720, grid.getVisibleRange().span(), 1e-8);
            assertEquals(first.span() * .72 * .72, grid.getVisibleYRange(0).span(), 1e-8);
            Range small = grid.getVisibleRange();
            key(surface, SWT.ARROW_LEFT);
            assertEquals(full, grid.getVisibleRange());
            assertTrue(grid.canZoomForward());
            key(surface, SWT.ARROW_RIGHT);
            assertEquals(small, grid.getVisibleRange());
            mouse(surface, SWT.MouseDown, 2, 182, 170);
            assertEquals(first, grid.getVisibleYRange(0));
            assertEquals(full, grid.getVisibleRange());

            grid.playAtRate(t -> full, 30);
            drag(surface, 1, 140, 110, 340, 310);
            assertFalse(grid.isPlaying());
            Range boxTime = grid.getVisibleRange(), boxY = grid.getVisibleYRange(0);
            assertTrue(boxTime.span() < 600 && boxY.span() < first.span());
            assertEquals(second, grid.getVisibleYRange(1));
            drag(surface, 3, 300, 240, 280, 260);
            assertTrue(grid.getVisibleRange().min() > boxTime.min());
            assertTrue(grid.getVisibleYRange(0).min() > boxY.min());
            grid.zoomBack();
            assertEquals(boxTime, grid.getVisibleRange());
            assertEquals(boxY, grid.getVisibleYRange(0));
            grid.zoomBack();
            assertEquals(full, grid.getVisibleRange());
            assertEquals(first, grid.getVisibleYRange(0));

            drag(surface, 1, 110, 120, 330, 121);
            assertEquals(first, grid.getVisibleYRange(0));
            assertFalse(grid.canZoomForward());
            assertTrue(grid.getVisibleRange().span() < full.span());
            grid.setReverseDragResetsZoom(true);
            drag(surface, 1, 330, 210, 110, 150);
            assertEquals(full, grid.getVisibleRange());
            assertEquals(first, grid.getVisibleYRange(0));
            grid.setReverseDragResetsZoom(false);
            drag(surface, 1, 330, 210, 110, 150);
            assertTrue(grid.getVisibleRange().span() < full.span());
            assertTrue(grid.getVisibleYRange(0).span() < first.span());
            grid.fitToData();
            // The navigator spans 800 pixels, with 108 pixels reserved for the name.
            int y = grid.getClientArea().height - 26;
            drag(surface, 1, 108, y, 308, y);
            assertEquals(new Range(250, 1000), grid.getVisibleRange());
            drag(surface, 1, 908, y, 708, y);
            assertEquals(new Range(250, 750), grid.getVisibleRange());
            drag(surface, 1, 508, y, 588, y);
            assertEquals(new Range(350, 850), grid.getVisibleRange());
            grid.zoomBack();
            assertEquals(new Range(250, 750), grid.getVisibleRange());
            grid.setNavigatorVisible(false);
            assertFalse(grid.isNavigatorVisible());
            grid.setSeries(series);
            assertFalse(grid.canZoomBack());
            assertFalse(grid.canZoomForward());
            grid.zoomYAt(1, .25, .5);
            assertEquals(second.at(.25), grid.getVisibleYRange(1).at(.25), 1e-8);
            assertThrows(IllegalArgumentException.class, () -> grid.zoomYAt(0, .5, -1));
            assertThrows(IndexOutOfBoundsException.class, () -> grid.zoomYAt(2, .5, .5));
            // Render a frame with values beyond both Y limits before closing the native surface.
            grid.setPlaybackWindow(full);
            boolean[] accepted = {false};
            grid.addListener(SWT.Selection, e -> {
                if (e.data instanceof RuntimeException error) throw error;
                if (e.data instanceof Range) {
                    accepted[0] = true;
                    painted[0] = false;
                    grid.pause();
                }
            });
            grid.playAtRate(t -> full, 30);
            deadline = System.nanoTime() + 10_000_000_000L;
            while (!accepted[0] || !painted[0]) {
                assertTrue(System.nanoTime() < deadline);
                if (!d.readAndDispatch()) Thread.sleep(1);
            }
            if (surface != grid) {
                assertNull(grid.getOpenGlFailure());
                Range beforeSwitch = grid.getVisibleYRange(1);
                grid.setOpenGlEnabled(false);
                while (!surface.isDisposed()) {
                    assertTrue(System.nanoTime() < deadline);
                    if (!d.readAndDispatch()) Thread.sleep(1);
                }
                assertEquals(beforeSwitch, grid.getVisibleYRange(1));
            }
            shell.dispose();
        } finally {
            d.dispose();
        }
    }

    private static void wheel(Control surface, int mask) {
        Event e = new Event();
        e.x = 240;
        e.y = 200;
        e.stateMask = mask;
        e.count = 1;
        surface.notifyListeners(SWT.MouseWheel, e);
    }

    private static void key(Control surface, int code) {
        Event e = new Event();
        e.keyCode = code;
        e.stateMask = SWT.ALT;
        surface.notifyListeners(SWT.KeyDown, e);
    }

    private static void drag(Control surface, int button, int x, int y, int endX, int endY) {
        mouse(surface, SWT.MouseDown, button, x, y);
        mouse(surface, SWT.MouseMove, button, (x + endX) / 2, (y + endY) / 2);
        mouse(surface, SWT.MouseMove, button, endX, endY);
        mouse(surface, SWT.MouseUp, button, endX, endY);
    }

    private static void mouse(Control surface, int type, int button, int x, int y) {
        Event e = new Event();
        e.x = x;
        e.y = y;
        e.button = button;
        if (type == SWT.MouseMove) e.stateMask = button == 1 ? SWT.BUTTON1 : SWT.BUTTON3;
        surface.notifyListeners(type, e);
    }
}
