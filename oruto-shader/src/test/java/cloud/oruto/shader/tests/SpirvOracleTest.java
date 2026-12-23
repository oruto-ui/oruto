package cloud.oruto.shader.tests;

import cloud.oruto.shader.ui.OrutoUiShaders;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Optional independent Vulkan validator. Never required to build or consume the bundle.
@NotNullByDefault
final class SpirvOracleTest {
    /// Validates each binary with the Vulkan 1.1 rules when the SDK tools are installed.
    @Test void vulkan11() throws IOException, InterruptedException {
        @Nullable String path = System.getenv("PATH");
        Assumptions.assumeTrue(path != null, "No executable search path");
        var tool = java.util.Arrays.stream(path.split(java.io.File.pathSeparator))
                .map(dir -> Path.of(dir, System.getProperty("os.name").startsWith("Windows") ? "spirv-val.exe" : "spirv-val"))
                .filter(Files::isExecutable).findFirst();
        Assumptions.assumeTrue(tool.isPresent(), "spirv-val unavailable");
        int count = 0;
        for (var entry : OrutoUiShaders.compileBundle().entries().keySet()) {
            var file = Files.createTempFile(Path.of("build"), entry, ".spv");
            try {
                Files.write(file, OrutoUiShaders.spirvBytes(entry));
                var check = new ProcessBuilder(tool.orElseThrow().toString(), "--target-env", "vulkan1.1", file.toString())
                        .redirectErrorStream(true).start();
                String log = new String(check.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                assertEquals(0, check.waitFor(), entry + ": " + log);
                count++;
            } finally {
                Files.deleteIfExists(file);
            }
        }
        assertEquals(18, count);
    }
}
