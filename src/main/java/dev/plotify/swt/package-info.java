/**
 * SWT controls for Eclipse RCP. Create and access widgets on the workbench display thread.
 * Set layout data as for any other SWT control. Disposing the parent releases child controls
 * and stops their workers. Stop application-owned subscriptions in the part's disposal hook.
 *
 * <p>Use {@link dev.plotify.swt.TimeSeriesGrid} for independent Y axes and shared time.
 * For example, with a parent using a fill layout and a receiver named {@code input}:</p>
 * <pre>{@code
 * TimeSeriesGrid grid = new TimeSeriesGrid(parent, SWT.NONE);
 * grid.setTimeZoomOnly(true);
 * grid.setReverseDragResetsZoom(true);
 * grid.follow(input, 5000, 30);
 * }</pre>
 *
 * <p>Use {@link dev.plotify.swt.ChartCanvas} for a single chart with a shared Y axis,
 * a legend and PNG export. Both controls accept {@link dev.plotify.swt.ChartStyle}.
 * Readers, clock functions and background filter predicates must avoid SWT calls.
 * Listen for failures in the data field of modification and selection events.</p>
 */
package dev.plotify.swt;
