package cloud.oruto.arch;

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
        try (var modules = Files.list(Path.of(".."))) {
            for (var module : modules.filter(path -> path.getFileName().toString()
                    .matches("oruto-(gpu-.*|platform-.*|output-.*|webview-system)")).toList()) {
                try (var files = Files.walk(module.resolve("src/main/java"))) {
                    for (var file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                        String source = Files.readString(file);
                        assertFalse(source.contains("invokeWithArguments"), file.toString());
                        assertFalse(source.matches("(?s).*?[.]downcallHandle[(][^;]+[.]invoke(Exact)?[(].*"), file.toString());
                    }
                }
            }
        }
    }
}
