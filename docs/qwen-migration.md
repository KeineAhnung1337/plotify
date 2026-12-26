# Qwen 4 35B handoff for a JFreeChart migration

Open the **application repository** in Qwen's coding environment and give it read access to the extracted Plotify 1.0.1 kit or source checkout. Replace `<PLOTIFY_ROOT>` below with the path containing Plotify's `docs/` and `examples/rcp/`. Paste the entire block. The agent needs edit and build access to the application. On a new session, reuse the same block and status file.

```text
Migrate every JFreeChart use in the current Java 17 Eclipse RCP application
to Plotify SWT 1.0.1. Implement and test the changes in the application.
Plotify reference directory = <PLOTIFY_ROOT>

1. Follow the application repo's instructions. Read docs/jfreechart-migration.md
   and docs/usage.md in the Plotify reference directory. Use the application's
   existing Maven/Tycho wrapper, target, product definitions and conventions.
   Keep the Plotify directory separate from the application you edit.

2. Read or create docs/plotify-migration-status.md in the application using
   the migration guide's template. Inventory all bundles, views, shared
   factories, data adapters, jobs, tests, exports and packaging. Establish
   the original build result and expected behavior. On resume, check the
   current files against the status and continue at the first unfinished row.

3. Wire dev.plotify:plotify-swt:1.0.1 through Maven, Tycho, OSGi and product
   assembly. Keep JFreeChart available while any caller still needs it.
   Work through one end-to-end use case at a time. Trace the real data source
   through the chart to listeners, selections and exports. Preserve part IDs,
   commands, preferences, data semantics and lifecycle. Use the matching
   section of docs/migration-examples.md and examples/rcp/src/example/.
   Verify signatures from the installed JAR. Use only the exported dev.plotify
   and dev.plotify.swt API. Do not copy demos or generate synthetic product data.
   Use ChartCanvas for one shared Y axis and TimeSeriesGrid for independent
   time plots. Keep SWT calls on the workbench display thread. Preserve
   missing samples, units, row IDs, filter semantics and export dimensions.

4. For each row, change code, add or update regression tests, run the focused
   build and record the result with file paths. Keep going after the inventory
   and after each row. Implement and test missing behavior within scope.
   Where parity remains unverified, keep that working path, identify the
   exact gap and continue with independent rows.
   Never approximate away a required feature or disable a failing test.

5. Once all required behaviors pass, remove temporary adapters and obsolete
   dependencies. Repeat the searches, clean build, tests and exported-product
   launch. Check the actual shipped bundles. Report COMPLETE only when the
   guide's exit checks pass. Otherwise report PARTIAL, remaining callers,
   blockers and unrun checks. Include commands, results and the status path.
```

For a limited context window, keep the status file, current consumer, its data source and the relevant example in context. Record the next concrete test or edit before switching views. The [migration guide](jfreechart-migration.md) defines completion. The [examples](migration-examples.md) cover the code changes.
