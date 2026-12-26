package dev.plotify.swt;

import dev.plotify.ChartFilter;
import dev.plotify.Chart;
import org.eclipse.swt.widgets.Control;
import java.util.function.Consumer;
import dev.plotify.Range;
import java.util.HashSet;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;

/** Non-blocking SWT dialog for choosing chart series and data bounds. */
public final class FilterDialog {
    private final Control canvas;
    private final ChartFilter current;
    private final Consumer<ChartFilter> onApply;
    private final Shell shell;
    private final Table series;
    private final Text xMin, xMax, yMin, yMax;
    private final Label error;

    FilterDialog(ChartCanvas canvas) {
        this(canvas, canvas.getChart(), canvas.getFilter(), canvas::setFilter);
    }

    public FilterDialog(Control canvas, Chart chart, ChartFilter current, Consumer<ChartFilter> onApply) {
        this.canvas = canvas;
        this.current = current;
        this.onApply = onApply;
        shell = new Shell(canvas.getShell(), SWT.DIALOG_TRIM | SWT.APPLICATION_MODAL | SWT.RESIZE);
        // A workbench shell can outlive the part that opened this dialog.
        Listener closeWithPart = e -> shell.dispose();
        canvas.addListener(SWT.Dispose, closeWithPart);
        shell.addDisposeListener(e -> {
            if (!canvas.isDisposed()) canvas.removeListener(SWT.Dispose, closeWithPart);
        });
        shell.setText("Chart filters");
        GridLayout layout = new GridLayout(3, false);
        layout.marginWidth = layout.marginHeight = 16;
        layout.verticalSpacing = 9;
        shell.setLayout(layout);
        label("Series", 3);
        series = new Table(shell, SWT.BORDER | SWT.CHECK | SWT.V_SCROLL);
        GridData rows = new GridData(SWT.FILL, SWT.FILL, true, true, 3, 1);
        rows.heightHint = series.getItemHeight() * Math.min(14, Math.max(2, chart.series().size()));
        rows.widthHint = 392;
        series.setLayoutData(rows);
        for (var s : chart.series()) {
            TableItem item = new TableItem(series, SWT.NONE);
            item.setText(s.name());
            item.setChecked(current.includes(s.name()));
        }
        label("Axis", 1);
        label("Minimum", 1);
        label("Maximum", 1);
        label("X", 1);
        xMin = field(current.xRange(), true);
        xMax = field(current.xRange(), false);
        label("Y", 1);
        yMin = field(current.yRange(), true);
        yMax = field(current.yRange(), false);
        label("Bounds include both endpoints. Blank fields have no limit.", 3);
        if (current.predicate() != null) label("The application's custom condition also applies.", 3);
        error = label("", 3);
        error.setForeground(shell.getDisplay().getSystemColor(SWT.COLOR_RED));
        Composite actions = new Composite(shell, SWT.NONE);
        actions.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 3, 1));
        GridLayout buttons = new GridLayout(5, false);
        buttons.marginHeight = buttons.marginWidth = 0;
        actions.setLayout(buttons);
        button(actions, "&Reset", () -> {
            for (TableItem item : series.getItems()) item.setChecked(true);
            for (Text field : new Text[]{xMin, xMax, yMin, yMax}) field.setText("");
            error.setText("");
        });
        button(actions, "Select &none", () -> {
            for (TableItem item : series.getItems()) item.setChecked(false);
        });
        new Label(actions, SWT.NONE).setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        button(actions, "Cancel", shell::close);
        shell.setDefaultButton(button(actions, "&Apply", this::apply));
    }

    private Label label(String text, int span) {
        Label label = new Label(shell, SWT.NONE);
        label.setText(text);
        label.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, false, false, span, 1));
        return label;
    }

    private static Button button(Composite parent, String text, Runnable onClick) {
        Button button = new Button(parent, SWT.PUSH);
        button.setText(text);
        button.addListener(SWT.Selection, e -> onClick.run());
        return button;
    }

    private Text field(Range range, boolean min) {
        Text text = new Text(shell, SWT.BORDER | SWT.SINGLE);
        text.setMessage("No limit");
        text.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        if (range != null) {
            double value = min ? range.min() : range.max();
            if (value != (min ? -Double.MAX_VALUE : Double.MAX_VALUE)) text.setText(Double.toString(value));
        }
        return text;
    }

    private static Range range(Text from, Text to) {
        String min = from.getText().strip(), max = to.getText().strip();
        if (min.isEmpty() && max.isEmpty()) return null;
        return new Range(min.isEmpty() ? -Double.MAX_VALUE : Double.parseDouble(min),
                         max.isEmpty() ? Double.MAX_VALUE : Double.parseDouble(max));
    }

    private void apply() {
        var selected = new HashSet<String>();
        for (TableItem item : series.getItems()) if (item.getChecked()) selected.add(item.getText());
        ChartFilter filter;
        if (canvas.isDisposed()) { shell.close(); return; }
        try {
            filter = new ChartFilter(selected.size() == series.getItemCount() ? null : selected,
                    range(xMin, xMax), range(yMin, yMax), current.predicate());
        } catch (IllegalArgumentException ex) {
            error.setText("Enter finite numbers with minimum ≤ maximum.");
            return;
        }
        shell.close();
        if (!canvas.isDisposed()) onApply.accept(filter);
    }

    public void open() {
        shell.pack();
        Point size = shell.getSize();
        shell.setMinimumSize(size);
        Rectangle parent = canvas.getShell().getBounds();
        shell.setLocation(parent.x + (parent.width - size.x) / 2, parent.y + (parent.height - size.y) / 2);
        shell.open();
    }
}
