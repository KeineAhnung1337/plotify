package dev.plotify.swt;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable SWT styling shared by ChartCanvas and TimeSeriesGrid.
 * Colors are 24-bit RGB. A null background uses the control background.
 * Line width zero chooses a width based on trace density.
 */
public record ChartStyle(Integer background, List<Integer> palette, Map<String, Integer> seriesColors,
                         int lineWidth, boolean gridLines, boolean toolbar, boolean legend, boolean footer) {
    public ChartStyle {
        palette = List.copyOf(palette);
        seriesColors = Map.copyOf(seriesColors);
        if (background != null) checkColor(background);
        palette.forEach(ChartStyle::checkColor);
        seriesColors.values().forEach(ChartStyle::checkColor);
        if (lineWidth < 0 || lineWidth > 16) throw new IllegalArgumentException("Line width must be 0 to 16");
    }

    private static void checkColor(int color) {
        if ((color & 0xff000000) != 0) throw new IllegalArgumentException("Expected 0xRRGGBB");
    }

    public static ChartStyle system() {
        return new ChartStyle(null, List.of(), Map.of(), 0, true, true, true, true);
    }

    public static ChartStyle light() { return system().withBackground(0xffffff); }
    public static ChartStyle dark() { return system().withBackground(0x101824); }

    public ChartStyle withBackground(int rgb) {
        return new ChartStyle(rgb, palette, seriesColors, lineWidth, gridLines, toolbar, legend, footer);
    }

    public ChartStyle withPalette(int... colors) {
        return new ChartStyle(background, Arrays.stream(colors).boxed().toList(), seriesColors,
                lineWidth, gridLines, toolbar, legend, footer);
    }

    /** Named colors take precedence over the repeating palette, even after filtering. */
    public ChartStyle withSeriesColor(String name, int rgb) {
        var map = new HashMap<>(seriesColors);
        map.put(name, rgb);
        return new ChartStyle(background, palette, map, lineWidth, gridLines, toolbar, legend, footer);
    }

    public ChartStyle withLineWidth(int width) {
        return new ChartStyle(background, palette, seriesColors, width, gridLines, toolbar, legend, footer);
    }

    public ChartStyle withGridLines(boolean visible) {
        return new ChartStyle(background, palette, seriesColors, lineWidth, visible, toolbar, legend, footer);
    }

    /** Set visibility of the single-chart toolbar, legend and status line. */
    public ChartStyle withChrome(boolean toolbar, boolean legend, boolean footer) {
        return new ChartStyle(background, palette, seriesColors, lineWidth, gridLines, toolbar, legend, footer);
    }
}
