package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.ui.Oruto3dShaders;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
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
            validateOne(tool.orElseThrow(), entry, OrutoUiShaders.spirvBytes(entry));
            count++;
        }
        for (var entry : Oruto3dShaders.compileBundle().entries().keySet()) {
            validateOne(tool.orElseThrow(), entry, Oruto3dShaders.spirvBytes(entry));
            count++;
        }
        assertEquals(24, count);
    }

    /// Invokes `spirv-val` for one compiled SPIR-V module.
    private static void validateOne(Path tool, String entry, byte[] spirv) throws IOException, InterruptedException {
        var file = Files.createTempFile(Path.of("build"), entry, ".spv");
        try {
            Files.write(file, spirv);
            var check = new ProcessBuilder(tool.toString(), "--target-env", "vulkan1.1", file.toString())
                    .redirectErrorStream(true).start();
            String log = new String(check.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(0, check.waitFor(), entry + ": " + log);
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
