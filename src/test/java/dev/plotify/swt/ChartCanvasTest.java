package dev.plotify.swt;

import dev.plotify.ChartFilter;
import dev.plotify.ChartType;
import dev.plotify.Range;
import dev.plotify.demo.Demo;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "plotify.swtTests", matches = "true")
class ChartCanvasTest {
    @Test void widgetInteractionExportAndFilterRaces() throws Exception {
        Display d = new Display();
        try {
            Shell shell = new Shell(d, SWT.NO_TRIM);
            shell.setLayout(new FillLayout());
            ChartCanvas canvas = new ChartCanvas(shell, SWT.NONE, Demo.production(400_000));
            shell.setSize(1100, 660);
            shell.open();
            int[] paints = {0};
            canvas.addPaintListener(e -> paints[0]++);
            await(d, () -> paints[0] > 0);
            snapshot(canvas);
            canvas.setChartStyle(ChartStyle.light().withSeriesColor("North ridge", 0x123456)
                    .withLineWidth(3).withChrome(false, false, false));
            assertEquals(0x12, canvas.getSeriesColor(0).getRed());
            assertEquals(0x56, canvas.getSeriesColor(0).getBlue());
            canvas.setChartStyle(ChartStyle.system());
            Range full = canvas.getVisibleRange();
            Event wheel = new Event();
            wheel.x = 440;
            wheel.y = 215;
            wheel.count = 1;
            canvas.notifyListeners(SWT.MouseWheel, wheel);
            assertTrue(canvas.getVisibleRange().span() < full.span());
            canvas.resetZoom();
            assertEquals(full, canvas.getVisibleRange());
            for (var type : ChartType.values()) {
                canvas.setChartType(type);
                var path = java.nio.file.Path.of("target", "demo-" + type + ".png");
                canvas.savePng(path);
                assertTrue(Files.size(path) > 4000);
                assertEquals(1100, new ImageData(path.toString()).width);
            }

            canvas.openFilters();
            Shell dialog = shell.getShells()[0];
            var fields = new java.util.ArrayList<Text>();
            for (var control : dialog.getChildren()) {
                if (control instanceof Table table) table.getItem(0).setChecked(false);
                if (control instanceof Text field) fields.add(field);
            }
            fields.get(0).setText("incorrect");
            dialog.getDefaultButton().notifyListeners(SWT.Selection, new Event());
            assertFalse(dialog.isDisposed());
            fields.get(0).setText(Double.toString(full.min()));
            fields.get(1).setText(Double.toString(full.max()));
            dialog.getDefaultButton().notifyListeners(SWT.Selection, new Event());
            assertTrue(dialog.isDisposed());
            assertEquals(full, canvas.getFilter().xRange());
            assertEquals(0, canvas.getFilteredSeries().get(0).size());
            assertEquals(400_000, canvas.getFilteredSeries().get(1).size());

            CountDownLatch started = new CountDownLatch(1);
            canvas.setFilter(ChartFilter.all().where((s, i) -> {
                if (i == 0) {
                    started.countDown();
                    try { Thread.sleep(1000); } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
                return false;
            }));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            for (int i = 0; i < 20; i++) canvas.setFilter(ChartFilter.all().withYRange(0, i));
            canvas.setFilter(ChartFilter.all().withSeries("North ridge").withYRange(70, 75));
            await(d, () -> !canvas.isFiltering());
            assertNull(canvas.getFilterError());
            var selected = canvas.getFilteredSeries();
            assertEquals(0, selected.get(1).size());
            assertTrue(selected.get(0).size() > 0);
            assertTrue(new Range(70, 75).contains(selected.get(0).y(0)));

            canvas.setFilter(ChartFilter.all().where((s, i) -> { throw new IllegalStateException("failed"); }));
            await(d, () -> !canvas.isFiltering());
            assertInstanceOf(IllegalStateException.class, canvas.getFilterError());
            assertSame(selected, canvas.getFilteredSeries());
            canvas.setFilter(ChartFilter.all().withYRange(-1, 0));
            canvas.setFilter(ChartFilter.all());
            assertFalse(canvas.isFiltering());
            assertEquals(400_000, canvas.getFilteredSeries().get(0).size());
            canvas.setFilter(ChartFilter.all().withYRange(1, 2));
            canvas.openFilters();
            Shell partDialog = shell.getShells()[0];
            canvas.dispose();
            assertTrue(partDialog.isDisposed());
            assertFalse(shell.isDisposed());
            shell.dispose();
            assertTrue(canvas.isDisposed());
        } finally {
            d.dispose();
        }
    }

    private static void await(Display display, BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "SWT operation timed out");
            if (!display.readAndDispatch()) Thread.sleep(1);
        }
    }

    private static void snapshot(ChartCanvas canvas) {
        Image image = new Image(canvas.getDisplay(), canvas.getClientArea());
        GC gc = new GC(canvas);
        try {
            gc.copyArea(image, 0, 0);
            ImageLoader loader = new ImageLoader();
            loader.data = new ImageData[] {image.getImageData()};
            loader.save("target/demo.png", SWT.IMAGE_PNG);
        } finally {
            gc.dispose();
            image.dispose();
        }
    }
}
