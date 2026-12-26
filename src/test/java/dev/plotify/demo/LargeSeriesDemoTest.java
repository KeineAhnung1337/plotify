package dev.plotify.demo;

import dev.plotify.Range;
import dev.plotify.swt.ChartStyle;
import dev.plotify.swt.TimeSeriesGrid;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "plotify.swtTests", matches = "true")
class LargeSeriesDemoTest {
    @Test void zoomSevenMillionPointsAndFitWithoutReplacingTheIndex() throws InterruptedException {
        Display display = new Display();
        try {
            Shell owner = new Shell(display);
            owner.setSize(1280, 640);
            LargeSeriesDemo.open(owner, ChartStyle.dark(), false);
            Shell shell = owner.getShells()[0];
            TimeSeriesGrid grid = (TimeSeriesGrid) shell.getChildren()[0];
            long deadline = System.nanoTime() + 15_000_000_000L;
            while (grid.getSeries().isEmpty()) {
                assertTrue(System.nanoTime() < deadline, shell.getText());
                if (!display.readAndDispatch()) Thread.sleep(1);
            }

            var data = grid.getSeries().get(0);
            assertEquals(7_000_000, data.size());
            Range full = new Range(0, 6_999_999);
            assertEquals(full, grid.getVisibleRange());
            for (int step = 0; step < 20; step++) {
                grid.zoomAt(.43, .72);
                assertEquals(full.at(.43), grid.getVisibleRange().at(.43), 1e-6);
            }
            assertEquals(9812, data.window(grid.getVisibleRange()).size());
            Event fit = new Event();
            fit.character = '0';
            grid.notifyListeners(SWT.KeyDown, fit);
            assertEquals(full, grid.getVisibleRange());
            assertSame(data, grid.getSeries().get(0));
            owner.dispose();
            assertTrue(grid.isDisposed());
        } finally {
            display.dispose();
        }
    }
}
