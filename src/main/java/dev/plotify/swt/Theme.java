package dev.plotify.swt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Control;

/** Resources owned by a single chart, rebuilt when its font or background changes. */
final class Theme implements AutoCloseable {
    private final List<Color> owned = new ArrayList<>();
    final ChartStyle style;
    final Map<String, Color> named = new HashMap<>();
    final Color sourceBackground;
    final Color background, ink, muted, grid, border, accent, tint;
    final Color[] series;
    final Font base, title, emphasis;

    Theme(Control control) { this(control, ChartStyle.system()); }

    Theme(Control control, ChartStyle style) {
        this.style = style;
        sourceBackground = control.getBackground();
        background = style.background() == null ? sourceBackground : color(style.background());
        boolean dark = background.getRed() * 3 + background.getGreen() * 6 + background.getBlue() < 1300;
        ink = color(dark ? 0xf0f4fc : 0x18263a);
        muted = color(dark ? 0xa2b1c8 : 0x5c6e86);
        grid = style.gridLines() ? color(dark ? 0x394659 : 0xe7ecf2) : background;
        border = color(dark ? 0x4c607a : 0xd7dfea);
        accent = color(dark ? 0x8db3ff : 0x265fd4);
        tint = color(dark ? 0x273c60 : 0xeef4ff);
        int[] rgb = dark
                ? new int[] {0x78a6ff, 0x3bd6aa, 0xffac6c, 0xc49bff, 0xff789a, 0x5cd2ef}
                : new int[] {0x326cec, 0x009b85, 0xeb812c, 0x8a56d7, 0xd9426d, 0x1285ac};
        style.seriesColors().forEach((name, value) -> named.put(name, color(value)));
        if (!style.palette().isEmpty()) rgb = style.palette().stream().mapToInt(Integer::intValue).toArray();
        series = new Color[style.palette().isEmpty() ? 40 : rgb.length];
        for (int i = 0; i < rgb.length; i++) series[i] = color(rgb[i]);
        for (int i = rgb.length; i < series.length; i++) {
            RGB extra = new RGB((i * 137.508f) % 360, dark ? 0.53f : 0.82f, dark ? 0.97f : 0.72f);
            series[i] = color(extra.red << 16 | extra.green << 8 | extra.blue);
        }
        base = control.getFont();
        FontData fd = base.getFontData()[0];
        fd.setStyle(SWT.BOLD);
        emphasis = new Font(control.getDisplay(), fd);
        fd.setHeight(fd.getHeight() + 5);
        title = new Font(control.getDisplay(), fd);
    }

    Color line(int id, String name) { return named.getOrDefault(name, series[id % series.length]); }

    private Color color(int rgb) {
        Color c = new Color(sourceBackground.getDevice(), rgb >> 16, (rgb >> 8) & 255, rgb & 255);
        owned.add(c);
        return c;
    }

    @Override public void close() {
        title.dispose();
        emphasis.dispose();
        owned.forEach(Color::dispose);
    }
}
