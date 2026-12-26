# Working with Plotify

This repository builds the chart library. The application that consumes it can live elsewhere. When migrating another repository, read [the migration guide](docs/jfreechart-migration.md) and [the public API guide](docs/usage.md) first. Use the other repository’s own build, target platform and code conventions.

For a product migration, use the [Qwen handoff](docs/qwen-migration.md), [inventory template](docs/jfreechart-migration.md#status-file) and [Java examples](docs/migration-examples.md). Track progress in the consuming repository. Run that application's own tests and exported product before claiming completion. The Plotify example verifies the library integration only.

## Entry points

- `pom.xml` builds the Java 17 JAR. `META-INF/MANIFEST.MF` exports `dev.plotify` and `dev.plotify.swt`. Keep Maven and OSGi versions aligned.
- `XYSeries`, `SeriesView`, `ChartFilter` and `ReplayClock` contain the data model, indexing, selection and playback clock. Public row indices on views are relative. Use `sourceIndex` for the original row.
- `LiveBuffer` accepts synchronous device frames and creates immutable recordings for replay or static display. The runnable `DataModesDemo` exercises all three modes.
- `TimeSeriesGrid` is the multiple-plot API. `GridWorker` prepares geometry on one worker and coalesces frames. `OpenGlGrid` is an optional desktop OpenGL backend.
- `ChartCanvas` is the single-chart API. `ChartPainter`, `PlotFrame`, `Theme` and `Scale` are implementation details.
- `src/demo/java/dev/plotify/demo` contains synthetic data and controls. The production bundle excludes this package. Keep reusable improvements in the exported API and its supporting library code.
- `examples/rcp` is an independent Tycho consumer that resolves Plotify through Maven. It provides concrete import and lifecycle examples.
- [Distribution and release checks](docs/distribution.md) cover the portable Maven repository, PDE target and standalone Equinox test. The Java 17 wrapper pins Maven 3.9.9 for Tycho 4.

## Engineering checks

1. Keep SWT ownership on the workbench display thread. The grid’s clock, reader and filter callbacks run on its worker. Release resources when the parent is disposed. Suppress stale completions.
2. Keep exact data separate from drawing samples. Test duplicates, NaN gaps, filtering, extreme values and single-sample peaks. Check that the time under the pointer remains fixed when zoom limits allow.
3. Preserve operation without JNA, OpenGL or an available GPU. Exercise the optional renderer separately when changing it.
4. Use `mvn test` for the headless suite. On a graphical desktop use `mvn -Dplotify.swtTests=true clean install`, then `mvn -f examples/rcp/pom.xml clean verify`. See the README for the Tycho and Maven combinations tested here.
5. For performance work, follow [the benchmark protocol](docs/performance.md). Report data shape, dimensions, renderer and resource limits. Keep machine-dependent timings out of unit assertions.

For a migration, deliver the per-view replacement inventory, code, tests, target-platform edits and remaining feature gaps. Preserve the existing rendering path for any use case that lacks a verified replacement.
