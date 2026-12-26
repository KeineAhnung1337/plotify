/**
 * Immutable chart data and selections, plus a bounded live receiver and a replay clock.
 * This package can be used without creating an SWT display.
 *
 * <p>Build {@link dev.plotify.XYSeries} on a background job for large inputs.
 * A {@link dev.plotify.SeriesView} retains the exact selected readings. Its row
 * indices are relative to the view. Use {@link dev.plotify.SeriesView#sourceIndex(int)}
 * to look up corresponding metadata in the original recording.</p>
 *
 * <p>For a synchronized receiver, append complete frames to a {@link dev.plotify.LiveBuffer}
 * in channel order. A {@link dev.plotify.LiveBuffer.Snapshot} owns its samples and remains
 * usable while the receiver continues writing. Grid timestamps are in milliseconds.</p>
 */
package dev.plotify;
