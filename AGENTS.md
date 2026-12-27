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

## Maven Central

- The verified namespace for `kxine.de` is `de.kxine`. Central validated `de.kxine:plotify-swt:1.0.1`. Use the root `pom.xml` for the current version. Keep the Java packages `dev.plotify` and `dev.plotify.swt` and the OSGi bundle name `dev.plotify.swt` unchanged. See [RCP integration](README.md#use-it-in-an-rcp-product).
- Validation and publication are separate steps. Before telling consumers a version is public, verify that it resolves from Central with a fresh Maven cache. For local development, run `./mvnw clean install` on JDK 17. Use a new version for changes to a published release.
- To prepare a release, run the [release checks](docs/distribution.md#release-verification), set `FINGERPRINT` to the full signing key fingerprint and run `./mvnw -Pcentral-bundle -Dgpg.keyname="$FINGERPRINT" clean deploy` in online mode. This profile signs and bundles locally with upload disabled. Keep private keys, backups, passphrases and tokens outside the repository.
- For [manual upload](docs/distribution.md#maven-central), select `target/central-publishing/central-bundle.zip`. The separate `-kit.zip` is for offline distribution. A later `clean` deletes both ZIPs.
- If Central cannot find the signing key, check the public fingerprint on both `keyserver.ubuntu.com` and `keys.openpgp.org`. For 1.0.1, validation succeeded after the same public key was available on both. [Verify the signatures](docs/distribution.md#verify-the-release-signature) on the POM and all three JARs before retrying the same ZIP in a new deployment.

## Engineering checks

1. Keep SWT ownership on the workbench display thread. The grid’s clock, reader and filter callbacks run on its worker. Release resources when the parent is disposed. Suppress stale completions.
2. Keep exact data separate from drawing samples. Test duplicates, NaN gaps, filtering, extreme values and single-sample peaks. Check that the time under the pointer remains fixed when zoom limits allow.
3. Preserve operation without JNA, OpenGL or an available GPU. Exercise the optional renderer separately when changing it.
4. Use `mvn test` for the headless suite. On a graphical desktop use `mvn -Dplotify.swtTests=true clean install`, then `mvn -f examples/rcp/pom.xml clean verify`. See the README for the Tycho and Maven combinations tested here.
5. For performance work, follow [the benchmark protocol](docs/performance.md). Report data shape, dimensions, renderer and resource limits. Keep machine-dependent timings out of unit assertions.

For a migration, deliver the per-view replacement inventory, code, tests, target-platform edits and remaining feature gaps. Preserve the existing rendering path for any use case that lacks a verified replacement.
