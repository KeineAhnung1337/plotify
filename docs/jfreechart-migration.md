# Migrating Eclipse RCP charts from JFreeChart

**Target** Java 17, Eclipse RCP, Maven/Tycho, Plotify SWT 1.0.1. Start with the [Qwen prompt](qwen-migration.md) if another agent will do the migration. Read the [public API guide](usage.md) before editing. A complete migration preserves the application's required behavior and removes its dependence on JFreeChart. Plotify covers a subset of JFreeChart. Use the [capability table](#2-choose-a-replacement-per-use-case) to decide what needs additional work.

Work in two directories. **Application root** means the product repository where the changes belong. **Plotify root** means this checkout or the extracted kit. Paths in links below are relative to this guide. Shell examples use a POSIX shell and ripgrep. On Windows use the project's Windows wrapper or run the searches in Git Bash.

## 1. Inventory the product

At the **application root**, read the project instructions, find the build used by CI, and run it before changing anything. Record existing failures separately. Search source, tests, build files and resources. Pass an explicit path so the commands work with redirected standard input.

```sh
# Direct dependencies, fully qualified names, package imports and reflective lookups
rg --hidden -n -i -g '!**/.git/**' -g '!**/target/**' -g '!**/bin/**' \
  'org[./]jfree|jfreechart|jcommon|jfree[.:_-](chart|swt)' .

# Follow these clues through wrappers, factories, handlers and consumers
rg -n -g '*.java' -g '*.kt' -g '!**/target/**' -g '!**/bin/**' \
  'ChartPanel|ChartComposite|SWT_AWT|ChartFactory|XYPlot|XYSeries|XYDataset|TimeSeriesCollection|NumberAxis|DateAxis|CategoryPlot|ChartUtils|ChartUtilities|ChartMouse|ChartEntity|DatasetChange|CombinedDomain|setRenderer|addOrUpdate|saveChartAs|writeChartAs' .

# Include ignored files when locating vendored JARs and target definitions
rg --files --hidden --no-ignore -g 'pom.xml' -g 'MANIFEST.MF' \
  -g '*.target' -g '*.product' -g 'feature.xml' -g 'plugin.xml' -g '*.e4xmi' \
  -g '*.launch' -g 'build.properties' -g '*.jar' \
  -g '!**/.git/**' -g '!**/target/**' -g '!**/bin/**' .
```

These commands exclude conventional build outputs. Adjust the exclusions if the application keeps target definitions or source files in a directory named `target` or `bin`. Inspect generated product content separately during the [final audit](#final-dependency-audit).

For each hit, trace **producer → dataset → factory or wrapper → view → listeners, tables and exports**. Search for references to the project's wrapper names even when their callers have no JFreeChart imports. Follow part IDs through `plugin.xml` or the e4 model. Check stored preferences, report jobs, indirect dependencies, serialized chart data and service registrations. Both libraries have names like `ChartFactory` and `XYSeries`. Classify hits by package. A matching name alone proves nothing.

### Status file

Create or update `docs/plotify-migration-status.md` in the **application**. Use one row per independently testable view, job or export. Include separate rows for shared APIs and product assembly. Replace the illustrative rows with real paths and IDs. Keep this file short enough to reopen after a context reset.

```markdown
# Plotify migration
Revision and environment | JDK, OS, SWT, Tycho, renderer, scaling, locale, zone
Baseline | exact command, result, existing failures, fixture and screenshot paths
Product | target, feature/product, launch command, packaged plug-in directory

| ID | Owner and callers | Behavior to preserve | Replacement | State | Evidence or blocker |
|---|---|---|---|---|---|
| V1 | bundle/path/Part.java, part ID | 40 channels, ms, seek, time zoom | TimeSeriesGrid | TODO | fixture path |
| E1 | bundle/path/Report.java | PDF at fixed size | investigate | GAP | PDF renderer required |
| P1 | feature.xml, product file | shipped bundles | dev.plotify.swt | TODO | launch pending |

Next action | ID, file, concrete change or test command
Remaining legacy references | path, reason, dependent IDs
```

Use `TODO`, `IN_PROGRESS`, `VERIFIED` or `GAP`. A row becomes `VERIFIED` after its behavior checks pass. Record the test name or command and observed result. Give each gap a specific missing behavior and the files that still rely on it. Update after every row, then continue. Before editing a shared factory, identify every consumer that would be affected.

## 2. Choose a replacement per use case

| Existing use | Plotify implementation | Check before removal |
| --- | --- | --- |
| `ChartPanel`, SWT `ChartComposite`, embedded AWT frame | Create `ChartCanvas` or `TimeSeriesGrid` directly under the SWT parent | Move actions, focus and disposal to SWT. Remove a bridge only when unused. |
| `JFreeChart`, `XYPlot`, line renderer | `ChartFactory.createXYLineChart` and `ChartCanvas` | One linear Y axis, shared by series. No renderer object graph. |
| `XYSeriesCollection`, `XYDataset` | `XYSeries.of` per channel, then varargs or `XYSeries[]` | Sort stably if order permits, retain source identity and duplicates. |
| `TimeSeriesCollection`, `DateAxis` | `createTimeSeriesChart` with epoch milliseconds and a zoned formatter | Match start, middle or end of each original time period, time zone and daylight-saving transitions. |
| Combined plots or many message charts | `TimeSeriesGrid` with one view per channel | Time in ms, relative X labels, stable independent Y bounds. One common window. |
| Repeated `addOrUpdate`, dataset change listener | `LiveBuffer.append` and `TimeSeriesGrid.follow` for uniform input, or immutable snapshot replacement for irregular data | Keep subscription and frame assembly in the application. Retain the original duplicate and out-of-order policy. |
| Series visibility or point filters | `ChartFilter` with names, X/Y bounds and predicate | Bounds include endpoints. Excluded and missing rows break lines. |
| Domain-axis range and restore | `ChartCanvas.setVisibleRange`, `resetZoom` or grid `setPlaybackWindow`, `zoomAt`, `fitToData` | Verify range after filtering, replay inspection and restore. |
| Series paints and strokes | `ChartStyle.withSeriesColor`, `withPalette`, `withLineWidth` | Global width, solid lines, RGB colors. No arbitrary Java2D strokes. |
| Tooltip, linked table or calculation | Single-chart hover, or exact `SeriesView` rows for downstream data | Keep a mapping to external row IDs. Drawing samples can omit rows. |
| `ChartUtils.saveChartAsPNG` | `ChartCanvas.savePng(Path)` after layout on the SWT thread | Uses the widget size and current window. No grid export or headless image API. |
| Scatter, area or bar renderer | `createScatterPlot`, `createAreaChart`, `createBarChart` | Numeric X only. Dense views show representative samples. Verify shape and zero baseline. |
| `setDomainAxis`, axis formatter, ticks | `Chart.withXFormatter` or a zoned formatter on a single time chart | Grid labels are relative to the window end. Absolute calendar ticks on a grid require extra work. |
| Dataset change notification | Publish a new immutable chart on SWT, or use live following | Reconnect business listeners at the source. Grid frames can be skipped. |
| Consumers of `ChartMouseEvent` or `XYItemEntity` | For a known X, use `view.nearest(x)` and `view.sourceIndex(i)` after checking `i >= 0` | Pixel-to-data conversion and exact entity targeting need a separate verified implementation. |

### Cases requiring additional implementation

- Category, stacked, pie, polar, financial, histogram binning and other specialized charts have no dedicated equivalent. Numeric bars only represent an existing numeric XY dataset.
- Arbitrary axis mappings, multiple Y axes on one plot, logarithmic scales, explicit numeric Y limits for a single ChartCanvas, annotations, markers, custom renderers and arbitrary item labels require additional work.
- Printing, PDF/SVG, custom image dimensions, headless chart rendering, Swing integrations, serialized chart instances, chart progress events and exact point hit testing need their own solutions.
- Dense scatter and bar views can omit intermediate points. If every point must be drawn or selectable, verify that requirement separately. Use the original data for exports and analysis.

If a requirement lacks a direct equivalent, look for a tested implementation in the application or implement the missing behavior within scope. For example, an existing report service may already support the export. Test it against the original output. Otherwise leave the working path in place, record `GAP` and continue with the other rows. A numeric bar chart cannot preserve category labels automatically. A widget PNG cannot satisfy a headless PDF job.

## 3. Wire Maven, OSGi and PDE

Resolve Plotify once. If Maven Central or the team's repository provides the version you need, use the dependency directly. Otherwise run **one** installation command at the **Plotify root** with JDK 17 and the same Maven local repository as the application. The [distribution guide](distribution.md) explains the kit, PDE directory and CI options.

| Available input | Run in the Plotify root |
| --- | --- |
| Extracted kit | `./mvnw install:install-file` |
| Writable source checkout | `./mvnw clean install` |

- Add `de.kxine:plotify-swt:1.0.1` to the consuming build and expose Maven bundles to the Tycho target using `pomDependencies` set to `consider`. See the [POM snippets](../README.md#use-it-in-an-rcp-product) and [compiled consumer POM](../examples/rcp/pom.xml). Supply the artifact to CI through the same build or the team's repository.
- Append `dev.plotify.swt;bundle-version="[1.0.1,2.0.0)"` to `Require-Bundle` in the view bundle, or import both exported packages. Keep the existing SWT requirement. Compare [the example manifest](../examples/rcp/META-INF/MANIFEST.MF).
- Include the bundle in the PDE target and the shipping feature or product. Keep the target's SWT host and native fragment aligned. Avoid packaging a second SWT copy. The optional [OpenGL path](usage.md#optional-opengl) needs the JNA bundle.
- Keep the workbench contribution ID, part state, commands, preferences and injection conventions. For a new e4 part modeled on [ReplayPart](../examples/rcp/src/example/ReplayPart.java), the example contribution URI is `bundleclass://dev.plotify.example/example.ReplayPart`. Use the product's actual bundle and class when porting. The example uses Jakarta annotations. For a classic view, use [PowerChart](../examples/rcp/src/example/PowerChart.java) from `createPartControl` and forward `setFocus` to the control.

If the bundle uses package imports, merge the following entries into its existing header. Use a single dependency style for Plotify. Retain the leading space on manifest continuation lines.

```text
Import-Package: dev.plotify;version="[1.0.1,2.0.0)",
 dev.plotify.swt;version="[1.0.1,2.0.0)"
```

Build the affected **application** bundle with the product's wrapper and target. Verify that both the IDE and Tycho resolve Plotify while JFreeChart still works. For an independent check, run `./mvnw -f examples/rcp/pom.xml clean verify` in the Plotify root. Add `-Psmoke` on a Linux graphical desktop. The example uses its own minimal target. Keep the product's existing target and Tycho version.

## 4. Migrate one row at a time

Start with a small representative XY view. Complete the following cycle for each row, then revisit the gaps.

1. **Capture a baseline.** Keep a fixed recording, quality flags, locale, time zone and display scaling. Record units, ordering, counts, missing values, extrema, initial zoom, cursor readouts, gestures, linked actions and exported output. Save a screenshot where visual behavior matters.
2. **Replace the data boundary.** Read the product's source before it constructs JFreeChart objects. Choose [immutable XY input](migration-examples.md#one-xy-chart) or [a live buffer](migration-examples.md#live-static-and-replay). A [temporary adapter](migration-examples.md#temporary-bridge) keeps the old dependency and must be tracked. Preserve the mapping from series and source row to product IDs.
3. **Replace the control.** Reuse the part and its existing parent, layout, handler IDs, focus and disposal hooks. Create the SWT control once. Remove obsolete AWT frames, listeners and timers from that path. Keep any bridge still used by another consumer. Replace exposed JFreeChart types in service interfaces, callers, mocks and tests together.
4. **Reconnect behavior.** Restore chart settings, filters, replay position, zoom, colors, table selection, context menus and exports in the correct order. Use the [event and reset table](usage.md#replacement-and-event-order). For a view that switches modes, test transitions in both directions. Keep user-owned controls and persisted settings.
5. **Verify the row.** Add assertions for the baseline using the product's actual data adapter. Run the affected tests and bundle build. Test the view in the application, including an empty dataset and closing during an update. Save evidence or a specific gap in the status file. Run the next independent row even if this one is blocked.

### Common errors to catch during review

| Symptom | Corrective action |
| --- | --- |
| Ambiguous `ChartFactory`, `XYSeries` or `Range` | Use explicit imports. Qualify the old type in transitional code. Remove wildcard imports from both chart libraries. |
| A method looks plausible but fails to compile | Check the version actually resolved. From the kit root run the command below. Methods on `example.TelemetryChart` belong to the example. |
| Filter changes stop live updates | Call `grid.follow(input, durationMillis, hz, filter)` again. A successful `grid.setFilter(chart, filter)` installs a recording. |
| New recording keeps scrolling or resets unexpectedly | Pause the grid and external clock before static display. Gate replay startup on the initial load. A filter also fires `SWT.Modify`. |
| Hidden series shift table selections | Match `view.source().name()` to the product ID. Resolve the row with `sourceIndex` on that exact view. |
| Selection or hover misses an item | Check X units, sorting, duplicate policy and gaps. A nearest X lookup cannot identify the original clicked shape by itself. |
| Bundle resolves in the IDE only | Inspect the Maven dependency, effective Tycho target, manifest and actual product feature together. See [troubleshooting](distribution.md#troubleshooting). |

```sh
jar=repository/de/kxine/plotify-swt/1.0.1/plotify-swt-1.0.1.jar
javap -classpath "$jar" -public dev.plotify.XYSeries dev.plotify.ChartFactory \
  dev.plotify.ChartFilter dev.plotify.SeriesView dev.plotify.LiveBuffer \
  dev.plotify.ReplayClock dev.plotify.swt.ChartCanvas dev.plotify.swt.TimeSeriesGrid
```

For a source build, set `jar=target/plotify-swt-1.0.1.jar`. Consult the [single-chart](../examples/rcp/src/example/PowerChart.java), [receiver](../examples/rcp/src/example/TelemetryChart.java) and [e4](../examples/rcp/src/example/ReplayPart.java) examples. Production classes come from `dev.plotify` and `dev.plotify.swt`. The library excludes the demo package.

## 5. Verify and retire dependencies

Run the checks relevant to each row. Record an explicit reason when a check does not apply. A required check that could not run remains open.

- [ ] **Data.** Compare counts, channel IDs, sorted source IDs, unit conversions, duplicate timestamps, NaN gaps, isolated peaks, inclusive endpoints, empty results and time-zone transitions. Use [the deterministic fixture](migration-examples.md#data-check) as a starting point. Verify exact linked-table and export data independently of drawing samples.
- [ ] **UI.** Test keyboard, mouse, legend toggles, focus, filter reset and failure, rapid filter replacement, resize, HiDPI, themes, persisted settings, hide/show, close during loading and reopen. Check that receiver subscriptions stop and reopen exactly once.
- [ ] **Telemetry.** Check live time-only zoom, static rectangle zoom and right-to-left reset where required. Verify pause, seek, speed change and wrapping or end-of-file behavior. Compare 40 channels at 100 Hz each, 4× replay and a 60-second window. Inspect a seven-million-row recording for pointer anchoring, pan limits and return to full extent. Record target PC, renderer, viewport, memory and timings using the [benchmark protocol](performance.md).
- [ ] **Exports and jobs.** Compare file type, dimensions, visible range, full versus filtered rows, locale and execution environment. Run unattended jobs without an active view if required.
- [ ] **Packaging.** Launch an exported product against a fresh workspace and check logs, SWT fallback without JNA, any required GPU path and bundle resolution. Keep the previous product available until validation succeeds.

### Final dependency audit

Once all required replacements work, remove temporary dataset adapters and unused JFreeChart or JCommon imports, Maven declarations, manifest entries, p2 units, feature entries, vendored JARs, launch settings and bridge code. Preserve dependencies used independently elsewhere. Rebuild the product from clean outputs, run the application's tests and launch the new exported product again.

Repeat the searches from section 1. Check transitive dependencies in every relevant Maven module and inspect the shipped product separately. Run these examples at the **application root** with its own wrapper, build profiles and exported directory. Use the project's equivalent dependency report if Tycho does not expose a Maven tree.

```sh
./mvnw dependency:tree '-Dincludes=org.jfree:*,jfree:*'
# Set PRODUCT_PLUGINS to the actual exported product's plugins directory.
rg --files --no-ignore "${PRODUCT_PLUGINS:?Set PRODUCT_PLUGINS}" | rg -i 'jfree|jcommon|plotify'
```

Inspect unpacked bundles, the resolved p2 target and nested JARs too. For a renamed or shaded bundle, run `jar tf "$BUNDLE_JAR" | rg '(^|/)org/jfree/|[jJ][fF]ree.*\.jar'` and inspect its manifest and any inner JARs. A clean text search or Maven tree alone cannot establish runtime independence. Classify remaining matches such as migration notes, shared libraries or third-party requirements.

Report **COMPLETE** only when all required rows are verified, every application and export path is independent of JFreeChart, all temporary bridges are gone, the shipped product has no JFreeChart dependency, and the clean build, tests and launch pass. Otherwise report **PARTIAL**. Include verified IDs, remaining callers and reasons, changed files, exact commands and results, skipped checks, measurement conditions and the next concrete action.
