package org.glavo.oruto.arch;

import org.jetbrains.annotations.*;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Ensures native dispatch never reconstructs the generic invocation adapter.
@NotNullByDefault
final class NoInvokeWithArgumentsTest {
    /// Scans every production backend, including optional modules.
    @Test void nativeDispatch() throws Exception {
        int scannedModules = 0;
        int scannedFiles = 0;
        try (var modules = Files.list(Path.of(System.getProperty("oruto.root", "../..")).resolve("modules"))) {
            for (var module : modules.filter(path -> path.getFileName().toString()
                    .matches("oruto-(gpu-.*|platform-.*|output-.*|webview-system|media-mpv|media-system|tui-native)")).toList()) {
                scannedModules++;
                try (var files = Files.walk(module.resolve("src/main/java"))) {
                    for (var file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                        scannedFiles++;
                        String source = Files.readString(file);
                        assertFalse(source.contains("invokeWithArguments"), file.toString());
                        assertFalse(source.matches("(?s).*?[.]downcallHandle[(][^;]+[.]invoke(Exact)?[(].*"), file.toString());
                    }
                }
            }
        }
        assertTrue(scannedModules > 0 && scannedFiles > 0, "No native backend sources scanned");
    }
}
