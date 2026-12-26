package dev.plotify.demo;

import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/** Launch the synthetic 40-message recording without an Eclipse workbench. */
public final class ReplayDemo {
    private ReplayDemo() {}

    public static void main(String[] args) {
        MessageReplay recording = new MessageReplay();
        Display display = new Display();
        try {
            Shell shell = new Shell(display);
            shell.setText("Plotify  ·  40 live message plots  ·  Zoom & Navigator");
            new ReplayPanel(shell, recording);
            Rectangle screen = display.getPrimaryMonitor().getClientArea();
            shell.setMinimumSize(960, 640);
            shell.setSize(Math.min(1840, screen.width - 50), Math.min(1080, screen.height - 70));
            shell.open();
            while (!shell.isDisposed()) {
                if (!display.readAndDispatch()) display.sleep();
            }
        } finally {
            display.dispose();
        }
    }
}
