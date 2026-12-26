# Installing and distributing Plotify SWT

The runtime is one Java 17 OSGi bundle. Its Maven coordinates are `dev.plotify:plotify-swt:1.0.1` and its bundle symbolic name is `dev.plotify.swt`. This build has no public repository configured for publication. Choose one delivery method below, then follow [the three RCP integration steps](../README.md#use-it-in-an-rcp-product).

## Portable kit

From a source checkout, run `./mvnw clean verify` to produce the kit, or `./mvnw clean install` to also install it locally. Use JDK 17. On Windows use `.\mvnw.cmd`. The wrapper downloads Maven 3.9.9 on first use and verifies its SHA-256 checksum. On Unix, have `unzip` available. Maven still needs access to a repository or cache for build plug-ins and the application's dependencies.

Copy `target/plotify-swt-1.0.1-kit.zip` and the matching `.zip.sha256` to the destination. Compare the digest with a trusted copy from the build. On Linux, run these commands from the directory containing both files.

```sh
sha256sum -c plotify-swt-1.0.1-kit.zip.sha256
unzip plotify-swt-1.0.1-kit.zip
cd plotify-swt-1.0.1
./mvnw install:install-file
```

The last command installs the exact binary, POM, sources and Javadoc into the Maven repository of the current user. Run it from the extracted kit root. The POM activates its installer when it detects the bundled repository. A different user, CI runner or Maven settings file can have a separate local repository.

| Kit path | Purpose |
| --- | --- |
| `repository/dev/plotify/plotify-swt/1.0.1/` | Maven repository layout with the four artifacts and checksum sidecars |
| `eclipse/plugins/` | Identical runtime JAR and Eclipse source bundle with PDE file names |
| `examples/rcp/` | Independent Tycho project with a single chart, an e4 replay part and a live receiver adapter |
| `docs/qwen-migration.md` | [Paste-ready prompt](qwen-migration.md) for an agent working in the consuming application |
| `src/main/java/` | Library sources |
| `src/demo/java/` and `src/test/java/` | Demos, automated checks and benchmarks, excluded from the runtime JAR |

To test the kit without installing Plotify, run `./mvnw -f examples/rcp/pom.xml clean verify` from its root. The example detects the adjacent file repository. For a minimal import test in your product, construct the [single chart](../examples/rcp/src/example/PowerChart.java) inside a part whose parent uses a fill layout. For telemetry, start with [TelemetryChart](../examples/rcp/src/example/TelemetryChart.java).

## Eclipse PDE and product assembly

1. Edit the existing target definition and add a Directory location pointing to the extracted `eclipse/` folder. Reload the target and check that `dev.plotify.swt` resolves. Include `dev.plotify.swt.source` for debugging. When building the library from the workspace source project, its optional renderer also needs JNA on the compile target.
2. Keep the product's SWT host and matching native fragment. The library compiles against SWT 3.128.0 and the standalone consumer uses 3.131.0. JNA is optional at runtime. Start with SWT and enable the [OpenGL path](usage.md#optional-opengl) after checking it on your hardware.
3. Add the runtime bundle to the feature that ships the view, or to the plug-in list of a plug-in-based product. A feature entry can look like this.

```xml
<plugin id="dev.plotify.swt" version="0.0.0" download-size="0" install-size="0" unpack="false"/>
```

4. Validate the product launch configuration and inspect the exported product. Include one Plotify runtime version and leave the source bundle out of the shipped application. Test a launch outside the development workspace to catch missing plug-ins. PDE target changes affect Eclipse. The Maven dependency and Tycho target configuration must also be present in the CI build.

## Team Maven repository

For a shared build, publish once to the team's approved Maven repository and let consumers use their normal Maven settings. Keep credentials in the CI secret store or Maven settings. Use a matching server ID and set `RELEASE_REPOSITORY_URL` to the writable releases repository. The following optional example uploads the **verified kit binaries** from its extracted root.

```sh
base=repository/dev/plotify/plotify-swt/1.0.1/plotify-swt-1.0.1
./mvnw org.apache.maven.plugins:maven-deploy-plugin:3.1.4:deploy-file \
  -DrepositoryId=internal-releases -Durl="$RELEASE_REPOSITORY_URL" \
  -Dfile="$base.jar" -DpomFile="$base.pom" \
  -Dsources="$base-sources.jar" -Djavadoc="$base-javadoc.jar"
```

Keep released versions immutable. To roll back, restore the previous Maven version, compatible OSGi range and product target together. For a new release, align the root version, bundle and exported package versions, example dependency and manifest, kit instructions and migration guide. Retain the verified ZIP and checksum in the team's release storage.

## Release verification

Run the following with JDK 17 from the source checkout. The first pair works on a headless build agent. The second pair requires a graphical desktop or a virtual X display with GTK.

```sh
./mvnw -B clean install
./mvnw -B -f examples/rcp/pom.xml clean verify

./mvnw -B -Dplotify.swtTests=true clean install
./mvnw -B -f examples/rcp/pom.xml -Psmoke clean verify
```

The library build runs [artifact checks](../src/test/java/dev/plotify/BundleIT.java) during `verify`, including Java class versions, manifest exports, source attachment, package contents and the kit's Maven checksums. The [Equinox launcher](../examples/rcp/EquinoxSmoke.java) puts only the framework on the JVM class path. It installs the resolved Maven bundles and runs the [smoke check](../examples/rcp/src/example/SmokeCheck.java) inside the consuming plug-in. This exercises SWT fallback without JNA, filtering, live capture, static display, replay and disposal. The launcher owns a separate display for this check only. Inside a workbench, use the existing display.

For an additional renderer check on Linux with Mesa and X11, run

```sh
GDK_BACKEND=x11 LIBGL_ALWAYS_SOFTWARE=1 ./mvnw -Dplotify.swtTests=true \
  -Dplotify.opengl=true -Dplotify.allowSoftwareGL=true -Dplotify.requireOpenGL=true test
```

The test flag requires an active GL context. This software run checks the rendering code. Measure hardware acceleration and frame times on a representative deployment machine using the [benchmark protocol](performance.md).

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Maven cannot resolve `plotify-swt` | Confirm the version and local repository used by the product build. Install the kit under that user or configure the team's repository. |
| Tycho reports a missing bundle | Check the consuming POM, `pomDependencies`, bundle version range and whether the target supplies SWT. For the Java 17 example, use the wrapper. Tycho 4.0.13 failed to initialize with Maven 3.10.0 in local testing. |
| Eclipse resolves the bundle but an exported product fails | Inspect the actual product's `plugins/` directory, feature list and native SWT fragment for the target OS and architecture. |
| No display or SWT native load error | Verify the graphical session and matching SWT fragment. Headless builds can omit the native test flags and smoke profile. |
| Grid reports SWT after a GL request | Inspect `getOpenGlFailure()`. Check JNA visibility, driver support and the windowing backend. |
