package dev.plotify.swt;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Locale;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.opengl.GLCanvas;
import org.eclipse.swt.opengl.GLData;

/** Optional desktop OpenGL compatibility renderer. All GL calls belong to the SWT thread. */
final class OpenGlGrid {
    static final int UNITS = 16;
    private static final int TEXTURE = 0x0de1, RGBA = 0x1908, UNSIGNED_BYTE = 0x1401;
    private static final int VERTICES = 0x8074, LINE_STRIP = 3, POINTS = 0, INT = 0x1404;
    private static final int QUADS = 7, BLEND = 0x0be2, NEAREST = 0x2600;
    private static final String GLYPHS = "0123456789.-—";
    private static final int AXES = 1, DIGITS = 2;
    private final int[] advance = new int[GLYPHS.length()];
    private IntBuffer vertices = ints(4096);
    private ByteBuffer texturePixels;
    private int cellWidth, cellHeight, viewportHeight;
    private double scale = 1;
    private boolean upload = true;
    final GLCanvas canvas;
    final String renderer;

    OpenGlGrid(TimeSeriesGrid parent) {
        String platform = SWT.getPlatform();
        if ("gtk".equals(platform) && System.getenv("WAYLAND_DISPLAY") != null
                && !"x11".equals(System.getenv("GDK_BACKEND"))) {
            throw new IllegalStateException("SWT GLX requires an X11 process. Start with GDK_BACKEND=x11");
        }
        if (!"gtk".equals(platform) && !("win32".equals(platform) && "64".equals(System.getProperty("sun.arch.data.model")))) {
            throw new IllegalStateException("OpenGL grid supports GTK/X11 and 64-bit Windows");
        }
        GL.init();
        GLData data = new GLData();
        data.doubleBuffer = true;
        canvas = new GLCanvas(parent, SWT.NO_BACKGROUND, data);
        try {
            resize(parent.getClientArea());
            current();
            Pointer name = GL.glGetString(0x1f01);
            if (name == null) throw new IllegalStateException("No OpenGL renderer");
            renderer = name.getString(0);
            String lower = renderer.toLowerCase(Locale.ROOT);
            if ((lower.contains("llvmpipe") || lower.contains("softpipe") || lower.contains("gdi generic")
                    || lower.contains("software rasterizer") || lower.contains("swiftshader"))
                    && !Boolean.getBoolean("plotify.allowSoftwareGL")) {
                throw new IllegalStateException("Software OpenGL detected: " + renderer);
            }
            GL.glEnable(BLEND);
            GL.glBlendFunc(0x0302, 0x0303);
            GL.glEnableClientState(VERTICES);
            check();
        } catch (RuntimeException | LinkageError | SWTError error) {
            canvas.dispose();
            throw error;
        }
    }

    private void current() {
        canvas.setCurrent();
        if (!canvas.isCurrent()) throw new IllegalStateException("OpenGL context unavailable");
    }

    void resize(Rectangle size) {
        canvas.setBounds(size);
        upload = true;
    }

    void invalidate() { upload = true; }

    void begin(Image background, Theme theme, int lineWidth) {
        current();
        Rectangle bounds = background.getBounds();
        if (upload) {
            ImageData pixels = pixelsAtDeviceZoom(background);
            scale = pixels.width / (double) bounds.width;
            viewportHeight = pixels.height;
            GL.glViewport(0, 0, pixels.width, pixels.height);
            GL.glMatrixMode(0x1701);
            GL.glLoadIdentity();
            GL.glOrtho(0, bounds.width, bounds.height, 0, -1, 1);
            GL.glMatrixMode(0x1700);
            GL.glLoadIdentity();
            texture(AXES, pixels, false);
            createDigits(theme);
            check();
            upload = false;
        }
        GL.glEnable(TEXTURE);
        GL.glBindTexture(TEXTURE, AXES);
        GL.glColor3f(1, 1, 1);
        GL.glBegin(QUADS);
        quad(0, 0, bounds.width, bounds.height, 0, 1);
        GL.glEnd();
        GL.glBindTexture(TEXTURE, DIGITS);
        GL.glLineWidth((float) Math.max(1, lineWidth * scale));
        GL.glPointSize((float) (4 * scale));
    }

    void number(String value, int right, int y, Color color) {
        tint(color);
        GL.glBegin(QUADS);
        for (int i = value.length() - 1; i >= 0; i--) {
            int glyph = GLYPHS.indexOf(value.charAt(i));
            if (glyph < 0) continue;
            right -= advance[glyph];
            quad(right, y, right + cellWidth, y + cellHeight,
                    (float) glyph / GLYPHS.length(), (float) (glyph + 1) / GLYPHS.length());
        }
        GL.glEnd();
    }

    void beginLines() {
        GL.glDisable(TEXTURE);
        GL.glEnable(0x0b20); // GL_LINE_SMOOTH
        GL.glScalef(1f / UNITS, 1f / UNITS, 1);
    }

    void trace(GridWorker.Trace trace, Color color, Rectangle area) {
        if (trace.clipped()) {
            GL.glEnable(0x0c11); // GL_SCISSOR_TEST
            GL.glScissor((int) Math.round(area.x * scale),
                    viewportHeight - (int) Math.round((area.y + area.height + 1) * scale),
                    (int) Math.round((area.width + 1) * scale), (int) Math.round((area.height + 1) * scale));
        }
        tint(color);
        for (int[] points : trace.lines()) {
            if (vertices.capacity() < points.length) vertices = ints(points.length * 2);
            vertices.clear().put(points).flip();
            GL.glVertexPointer(2, INT, 0, vertices);
            GL.glDrawArrays(points.length == 2 ? POINTS : LINE_STRIP, 0, points.length / 2);
        }
        if (trace.atEnd() && !trace.lines().isEmpty()) {
            GL.glDrawArrays(POINTS, vertices.limit() / 2 - 1, 1);
        }
        if (trace.clipped()) GL.glDisable(0x0c11);
    }

    private void fill(int x, int y, int width, int height, Color color, int alpha) {
        GL.glColor4f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, alpha / 255f);
        GL.glVertex2i(x, y);
        GL.glVertex2i(x + width, y);
        GL.glVertex2i(x + width, y + height);
        GL.glVertex2i(x, y + height);
    }

    void finish(GridNavigation navigation, Theme theme) {
        GL.glLoadIdentity();
        GL.glDisable(0x0b20);
        GL.glBegin(QUADS);
        navigation.draw(this::fill, theme);
        GL.glEnd();
        check();
        canvas.swapBuffers();
    }

    private static void tint(Color color) {
        GL.glColor3f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f);
    }

    private static void quad(int x, int y, int right, int bottom, float u, float v) {
        GL.glTexCoord2f(u, 0); GL.glVertex2i(x, y);
        GL.glTexCoord2f(v, 0); GL.glVertex2i(right, y);
        GL.glTexCoord2f(v, 1); GL.glVertex2i(right, bottom);
        GL.glTexCoord2f(u, 1); GL.glVertex2i(x, bottom);
    }

    private void createDigits(Theme theme) {
        GC metrics = new GC(canvas);
        try {
            metrics.setFont(theme.emphasis);
            cellHeight = metrics.getFontMetrics().getHeight() + 2;
            cellWidth = 0;
            for (int i = 0; i < advance.length; i++) {
                advance[i] = metrics.stringExtent(GLYPHS.substring(i, i + 1)).x;
                cellWidth = Math.max(cellWidth, advance[i] + 2);
            }
        } finally { metrics.dispose(); }
        Image atlas = new Image(canvas.getDisplay(), cellWidth * GLYPHS.length(), cellHeight);
        try {
            GC gc = new GC(atlas);
            try {
                gc.setBackground(canvas.getDisplay().getSystemColor(SWT.COLOR_BLACK));
                gc.setForeground(canvas.getDisplay().getSystemColor(SWT.COLOR_WHITE));
                gc.setFont(theme.emphasis);
                gc.fillRectangle(atlas.getBounds());
                for (int i = 0; i < advance.length; i++) {
                    gc.drawString(GLYPHS.substring(i, i + 1), i * cellWidth, 0, true);
                }
            } finally { gc.dispose(); }
            texture(DIGITS, pixelsAtDeviceZoom(atlas), true);
        } finally { atlas.dispose(); }
    }

    // Keep the SWT 3.128 baseline while uploading physical pixels on HiDPI screens.
    @SuppressWarnings("deprecation")
    private static ImageData pixelsAtDeviceZoom(Image image) {
        return image.getImageDataAtCurrentZoom();
    }

    private void texture(int id, ImageData data, boolean glyphs) {
        PaletteData p = data.palette;
        if (!p.isDirect) throw new IllegalStateException("OpenGL requires direct color");
        // glTexImage2D consumes client memory synchronously. Share one staging
        // buffer between axes and digits across navigation and resize events.
        int size = Math.multiplyExact(4, Math.multiplyExact(data.width, data.height));
        if (texturePixels == null || texturePixels.capacity() < size
                || (!glyphs && texturePixels.capacity() / 4 > size)) {
            texturePixels = ByteBuffer.allocateDirect(size);
        }
        ByteBuffer bytes = texturePixels.clear();
        int[] row = new int[data.width];
        for (int y = 0; y < data.height; y++) {
            data.getPixels(0, y, data.width, row, 0);
            for (int pixel : row) {
                byte r = component(pixel, p.redMask, p.redShift);
                if (glyphs) bytes.put((byte) 255).put((byte) 255).put((byte) 255).put(r);
                else bytes.put(r).put(component(pixel, p.greenMask, p.greenShift))
                        .put(component(pixel, p.blueMask, p.blueShift)).put((byte) 255);
            }
        }
        GL.glBindTexture(TEXTURE, id);
        GL.glTexParameteri(TEXTURE, 0x2801, NEAREST);
        GL.glTexParameteri(TEXTURE, 0x2800, NEAREST);
        GL.glTexImage2D(TEXTURE, 0, RGBA, data.width, data.height, 0, RGBA, UNSIGNED_BYTE, bytes.flip());
    }

    private static byte component(int pixel, int mask, int shift) {
        int value = pixel & mask;
        return (byte) (shift < 0 ? value >>> -shift : value << shift);
    }

    private static IntBuffer ints(int size) {
        return ByteBuffer.allocateDirect(size * Integer.BYTES).order(ByteOrder.nativeOrder()).asIntBuffer();
    }

    private static void check() {
        int error = GL.glGetError();
        if (error != 0) throw new IllegalStateException("OpenGL error 0x" + Integer.toHexString(error));
    }

    // Only desktop GL 1.1 entry points, loaded on explicit request. Each GLCanvas
    // owns an independent context, which also owns both textures until disposal.
    private static final class GL {
        static { Native.register(GL.class, "win32".equals(SWT.getPlatform()) ? "opengl32" : "GL"); }
        static void init() {}
        static native Pointer glGetString(int what);
        static native int glGetError();
        static native void glViewport(int x, int y, int width, int height);
        static native void glMatrixMode(int mode);
        static native void glLoadIdentity();
        static native void glScalef(float x, float y, float z);
        static native void glOrtho(double left, double right, double bottom, double top, double near, double far);
        static native void glEnable(int what);
        static native void glDisable(int what);
        static native void glBlendFunc(int source, int destination);
        static native void glBindTexture(int target, int texture);
        static native void glTexParameteri(int target, int name, int value);
        static native void glTexImage2D(int target, int level, int format, int width, int height, int border,
                                        int inputFormat, int type, ByteBuffer pixels);
        static native void glScissor(int x, int y, int width, int height);
        static native void glColor4f(float r, float g, float b, float a);
        static native void glColor3f(float r, float g, float b);
        static native void glBegin(int mode);
        static native void glEnd();
        static native void glVertex2i(int x, int y);
        static native void glTexCoord2f(float u, float v);
        static native void glPointSize(float size);
        static native void glLineWidth(float width);
        static native void glEnableClientState(int state);
        static native void glVertexPointer(int size, int type, int stride, IntBuffer vertices);
        static native void glDrawArrays(int mode, int first, int count);
    }
}
