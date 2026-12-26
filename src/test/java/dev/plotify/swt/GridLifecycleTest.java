package dev.plotify.swt;

import dev.plotify.LiveBuffer;
import dev.plotify.Range;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "plotify.swtTests", matches = "true")
class GridLifecycleTest {
    @Test void hidingAndReopeningAWorkbenchPartResumesLiveAndReplay() throws Exception {
        Display display = new Display();
        try {
            Shell shell = new Shell(display);
            shell.setSize(800, 400);
            shell.setLayout(new FillLayout());
            Composite part = new Composite(shell, SWT.NONE);
            part.setLayout(new FillLayout());
            TimeSeriesGrid grid = new TimeSeriesGrid(part, SWT.NONE);
            var input = new LiveBuffer(List.of("Sensor"), 100, 10, 100);
            input.append(1);
            grid.follow(input, 1000, 30);
            shell.open();
            await(display, () -> grid.getVisibleRange().max() == 100);
            if (Boolean.getBoolean("plotify.requireOpenGL")) {
                assertTrue(grid.getRenderer().startsWith("OpenGL"), grid.getOpenGlFailure());
                System.out.println(grid.getRenderer());
            }
            grid.setVisible(false);
            input.append(2);
            grid.setVisible(true);
            await(display, () -> grid.getVisibleRange().max() == 110);
            assertThrows(NullPointerException.class, () -> grid.playAtRate(null, 30));
            assertTrue(grid.isFollowing());

            var ticks = new AtomicInteger();
            grid.playAtRate(now -> {
                int t = ticks.incrementAndGet();
                return new Range(t, t + 1000);
            }, 30);
            await(display, () -> grid.getVisibleRange().min() > 0);
            part.setVisible(false);
            Range held = grid.getVisibleRange();
            // Pump SWT while the view is hidden, then expose the same controls.
            var completed = new boolean[1];
            display.timerExec(180, () -> completed[0] = true);
            await(display, () -> completed[0]);
            assertEquals(held, grid.getVisibleRange());
            part.setVisible(true);
            await(display, () -> grid.getVisibleRange().min() > held.min());
            assertTrue(grid.isPlaying());
            shell.dispose();
            assertTrue(grid.isDisposed());
        } finally {
            display.dispose();
        }
    }

    private static void await(Display display, BooleanSupplier done) throws InterruptedException {
        long start = System.nanoTime();
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() - start < 5_000_000_000L, "Grid stopped updating");
            if (!display.readAndDispatch()) Thread.sleep(1);
        }
    }
}
