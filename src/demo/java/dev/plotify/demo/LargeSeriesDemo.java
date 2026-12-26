package dev.plotify.demo;

import dev.plotify.swt.ChartStyle;
import dev.plotify.XYSeries;
import dev.plotify.swt.TimeSeriesGrid;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Shell;

/** Interactive scale test. Only the indexed data and a screen-sized trace are retained. */
public final class LargeSeriesDemo {
    public static final int COUNT = 7_000_000;
    private LargeSeriesDemo() {}

    public static XYSeries recording() {
        return XYSeries.generate("Sensor 01", 0, 1, COUNT, i -> {
            double wave = Math.sin(i * 0.000023) * 20 + Math.cos(i * 0.000013) * 15
                    + Math.sin(i * 0.0031) * 3 + Math.sin(i * 0.394) * 1.2;
            return 50 + wave + (i % 319_427 == 0 ? 17 : 0);
        });
    }

    static void open(Shell owner, ChartStyle style, boolean gpu) {
        open(owner, style, gpu, false);
    }

    static void open(Shell owner, ChartStyle style, boolean gpu, boolean reverseReset) {
        Shell shell = new Shell(owner, SWT.SHELL_TRIM);
        shell.setText("Plotify  ·  Indexing 7,000,000 readings…");
        shell.setLayout(new FillLayout());
        TimeSeriesGrid grid = new TimeSeriesGrid(shell, SWT.NONE);
        grid.setChartStyle(style);
        grid.setReverseDragResetsZoom(reverseReset);
        grid.setOpenGlEnabled(gpu);
        grid.addListener(SWT.Modify, e -> {
            if (e.data instanceof RuntimeException error) {
                shell.setText("Loading failed  ·  " + error.getMessage());
                return;
            }
            grid.fitToData();
            grid.setFocus();
        });
        grid.addListener(SWT.Selection, e -> {
            if (grid.getSeries().isEmpty()) return;
            int count = grid.getSeries().get(0).window(grid.getVisibleRange()).size();
            shell.setText(String.format(java.util.Locale.US,
                    "Plotify  ·  %,d / 7,000,000 readings   ·   Left drag to zoom   ·   Right drag to pan   ·   0 to fit", count));
        });
        shell.setSize(Math.min(1280, owner.getSize().x), Math.min(640, owner.getSize().y));
        shell.open();
        grid.loadSeries(() -> List.of(recording().view()));
    }
}
