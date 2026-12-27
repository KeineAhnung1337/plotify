package dev.plotify;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Inspect the deliverables after package, independently of target/classes. */
class BundleIT {
    private static final String VERSION = System.getProperty("plotify.version");
    private static final String NAME = "plotify-swt-" + VERSION;
    private static final Path OUTPUT = Path.of(System.getProperty("plotify.output"));

    @Test void java17BundleAndIdeAttachmentsMatchTheMavenVersion() throws Exception {
        try (var jar = new JarFile(OUTPUT.resolve(NAME + ".jar").toFile());
             var sources = new JarFile(OUTPUT.resolve(NAME + "-sources.jar").toFile());
             var docs = new JarFile(OUTPUT.resolve(NAME + "-javadoc.jar").toFile())) {
            var headers = jar.getManifest().getMainAttributes();
            assertEquals("dev.plotify.swt", headers.getValue("Bundle-SymbolicName"));
            byte[] license = Files.readAllBytes(Path.of("LICENSE"));
            for (var artifact : List.of(jar, sources)) {
                assertNotNull(artifact.getEntry("META-INF/maven/de.kxine/plotify-swt/pom.properties"));
                var entry = artifact.getEntry("META-INF/LICENSE");
                assertNotNull(entry, artifact.getName());
                try (var input = artifact.getInputStream(entry)) {
                    assertArrayEquals(license, input.readAllBytes(), artifact.getName());
                }
            }
            assertEquals(VERSION, headers.getValue("Bundle-Version"));
            assertEquals("JavaSE-17", headers.getValue("Bundle-RequiredExecutionEnvironment"));
            assertEquals("dev.plotify;version=\"" + VERSION + "\",dev.plotify.swt;version=\"" + VERSION + "\"",
                    headers.getValue("Export-Package"));
            assertTrue(headers.getValue("Require-Bundle").startsWith("org.eclipse.swt;"));
            assertTrue(headers.getValue("Import-Package").contains("resolution:=optional"));
            assertEquals("dev.plotify.swt;version=\"" + VERSION + "\";roots:=\".\"",
                    sources.getManifest().getMainAttributes().getValue("Eclipse-SourceBundle"));
            for (var artifact : List.of(jar, sources, docs)) {
                assertFalse(artifact.stream().anyMatch(e -> e.getName().contains("dev/plotify/demo/")));
            }
            for (var entry : jar.stream().filter(e -> !e.isDirectory()).toList()) {
                String path = entry.getName();
                if (path.startsWith("META-INF/")) continue;
                assertTrue(path.startsWith("dev/plotify/") && path.endsWith(".class"), path);
                try (var bytes = new DataInputStream(jar.getInputStream(entry))) {
                    bytes.skipNBytes(6);
                    assertEquals(61, bytes.readUnsignedShort(), path);
                }
            }
            for (String type : List.of("LiveBuffer", "XYSeries", "swt/ChartCanvas", "swt/TimeSeriesGrid")) {
                String path = "dev/plotify/" + type;
                assertNotNull(jar.getEntry(path + ".class"));
                assertNotNull(sources.getEntry(path + ".java"));
                // Javadoc can prefix pages with the automatic module name.
                assertTrue(docs.getEntry(path + ".html") != null
                        || docs.getEntry("dev.plotify.swt/" + path + ".html") != null, path);
            }
        }
    }

    @Test void kitContainsTheSameBinariesForMavenAndPdeWithValidChecksums() throws Exception {
        try (var kit = new ZipFile(OUTPUT.resolve(NAME + "-kit.zip").toFile())) {
            String repo = "repository/de/kxine/plotify-swt/" + VERSION + "/" + NAME;
            assertArrayEquals(Files.readAllBytes(Path.of("LICENSE")), read(kit, "LICENSE"));
            for (String suffix : List.of(".pom", ".jar", "-sources.jar", "-javadoc.jar")) {
                Path expected = suffix.equals(".pom") ? Path.of("pom.xml") : OUTPUT.resolve(NAME + suffix);
                byte[] artifact = read(kit, repo + suffix);
                assertArrayEquals(Files.readAllBytes(expected), artifact);
                for (String algorithm : List.of("SHA-1", "SHA-256")) {
                    String sidecar = algorithm.equals("SHA-1") ? ".sha1" : ".sha256";
                    String hash = HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(artifact));
                    assertEquals(hash, new String(read(kit, repo + suffix + sidecar), StandardCharsets.US_ASCII).trim());
                }
            }
            assertArrayEquals(read(kit, repo + ".jar"), read(kit, "eclipse/plugins/dev.plotify.swt_" + VERSION + ".jar"));
            assertArrayEquals(read(kit, repo + "-sources.jar"),
                    read(kit, "eclipse/plugins/dev.plotify.swt.source_" + VERSION + ".jar"));
        }
    }

    private static byte[] read(ZipFile zip, String path) throws IOException {
        var entry = zip.getEntry(NAME + "/" + path);
        assertNotNull(entry, path);
        try (var input = zip.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }
}
