package example;

import dev.plotify.ChartFactory;
import dev.plotify.ChartFilter;
import dev.plotify.XYSeries;
import dev.plotify.swt.ChartCanvas;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

/** Call from ViewPart.createPartControl or an e4 part's creation method. */
public final class PowerChart {
    public ChartCanvas create(Composite parent) {
        XYSeries output = XYSeries.regular("Output", 0, 1, 25, 30, 42, 38, 45, 50, 29);
        ChartCanvas plot = new ChartCanvas(parent, SWT.NONE,
                ChartFactory.createXYLineChart("Power", "Seconds", "MW", output));
        plot.setFilter(ChartFilter.all().withXRange(1, 6).withYRange(0, 48));
        return plot;
    }
}
