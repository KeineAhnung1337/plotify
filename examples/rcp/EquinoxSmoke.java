import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.eclipse.osgi.launch.EquinoxFactory;
import org.osgi.framework.Bundle;
import org.osgi.framework.Constants;
import org.osgi.framework.FrameworkEvent;

/** Launch with only Equinox on the JVM class path. All application classes must resolve via OSGi. */
public final class EquinoxSmoke {
    public static void main(String[] args) throws Exception {
        Path bundles = Path.of(args[0]);
        var framework = new EquinoxFactory().newFramework(Map.of(
                Constants.FRAMEWORK_STORAGE, bundles.resolveSibling("equinox").toString(),
                Constants.FRAMEWORK_STORAGE_CLEAN, Constants.FRAMEWORK_STORAGE_CLEAN_ONFIRSTINIT));
        framework.start();
        try {
            var context = framework.getBundleContext();
            try (var files = Files.list(bundles)) {
                for (Path jar : files.filter(p -> p.toString().endsWith(".jar")).toList()) {
                    if (jar.getFileName().toString().equals("org.eclipse.osgi.jar")) continue;
                    Bundle installed = context.installBundle(jar.toUri().toString());
                    if ("com.sun.jna".equals(installed.getSymbolicName())) {
                        throw new AssertionError("Optional JNA leaked into the SWT-only target");
                    }
                }
            }
            Bundle app = context.installBundle(Path.of(args[1]).toUri().toString());
            app.start();
            app.loadClass("example.SmokeCheck").getMethod("run").invoke(null);
            System.out.println("Equinox loaded the installed Plotify bundle and disposed both SWT controls.");
        } finally {
            framework.stop();
            if (framework.waitForStop(5000).getType() == FrameworkEvent.WAIT_TIMEDOUT) {
                throw new AssertionError("Equinox shutdown timed out");
            }
        }
    }
}
