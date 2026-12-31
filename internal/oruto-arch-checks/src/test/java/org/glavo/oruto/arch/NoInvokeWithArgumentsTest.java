package org.glavo.oruto.arch;

import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Ensures native dispatch never reconstructs the generic invocation adapter.
@NotNullByDefault
final class NoInvokeWithArgumentsTest {
    /// Scans every FFM backend and ABI helper module configured in Gradle (`oruto.ffmModules`).
    @Test void nativeDispatch() throws Exception {
        String configured = System.getProperty("oruto.ffmModules", "");
        assertFalse(configured.isBlank(), "Missing -Doruto.ffmModules system property");
        String[] moduleNames = configured.split(",");
        Path modulesRoot = Path.of(System.getProperty("oruto.root", "../..")).resolve("modules");
        int scannedModules = 0;
        int scannedFiles = 0;
        for (String name : moduleNames) {
            Path moduleDir = modulesRoot.resolve(name.trim());
            assertTrue(Files.isDirectory(moduleDir), "Missing FFM module directory: " + moduleDir);
            scannedModules++;
            try (var files = Files.walk(moduleDir.resolve("src/main/java"))) {
                for (var file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                    scannedFiles++;
                    String source = Files.readString(file);
                    assertFalse(source.contains("invokeWithArguments"), file.toString());
                    assertFalse(source.matches("(?s).*?[.]downcallHandle[(][^;]+[.]invoke(Exact)?[(].*"), file.toString());
                }
            }
        }
        assertEquals(moduleNames.length, scannedModules, "Expected every configured FFM module to be scanned");
        assertTrue(scannedModules >= 18 && scannedFiles > 0, "Unexpected FFM module scan count: " + scannedModules);
    }
}
