package example;

import java.util.List;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/** Runs in the consumer's bundle class loader during the optional desktop verification. */
public final class SmokeCheck {
    private SmokeCheck() {}

    public static void run() throws InterruptedException {
        Display display = new Display();
        try {
            Shell shell = new Shell(display);
            shell.setLayout(new FillLayout());
            var chart = new PowerChart().create(shell);
            var device = new TelemetryChart(shell, List.of("A", "B"), 10_000);
            var grid = device.control();
            if (grid.setOpenGlEnabled(true) || grid.getOpenGlFailure() == null) {
                throw new AssertionError("Expected SWT fallback without JNA");
            }
            shell.setSize(900, 400);
            shell.open();
            for (int i = 0; i < 100; i++) device.receive(new double[]{i, -i});
            await(display, () -> !chart.isFiltering() && grid.getVisibleRange().max() == 10_990);
            if (chart.getFilterError() != null || chart.getFilteredSeries().get(0).size() != 5) {
                throw new AssertionError("Incorrect chart filter result");
            }
            var capture = device.capture();
            device.showStatic(capture);
            if (grid.isPlaying() || grid.getVisibleRange().span() != 990) {
                throw new AssertionError("Incorrect static extent");
            }
            device.replay(capture, 4);
            await(display, () -> grid.getVisibleRange().max() > 10_000);
            shell.dispose();
            if (!chart.isDisposed() || !grid.isDisposed()) throw new AssertionError("Controls leaked");
        } finally {
            display.dispose();
        }
    }

    private static void await(Display display, BooleanSupplier ready) throws InterruptedException {
        long start = System.nanoTime();
        while (!ready.getAsBoolean()) {
            if (System.nanoTime() - start > 10_000_000_000L) throw new AssertionError("No grid update");
            if (!display.readAndDispatch()) Thread.sleep(1);
        }
    }
}
