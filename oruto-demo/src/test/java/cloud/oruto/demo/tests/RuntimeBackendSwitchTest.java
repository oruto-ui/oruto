package cloud.oruto.demo.tests;

import org.jetbrains.annotations.*;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.*;
import static org.junit.jupiter.api.Assertions.*;

/// Runs the packaged Studio with a hidden window and its real provider registrations.
@NotNullByDefault
class RuntimeBackendSwitchTest {
    /// Rejected and redundant requests preserve edits, playback, focus and scroll.
    @Test void virtualWorkspace() throws Exception { run("headless", "cpu"); }

    /// Includes Vulkan round trips whenever a compatible device is available.
    @Test @EnabledOnOs(OS.WINDOWS)
    void nativeWorkspace() throws Exception { run("win32", "d3d11"); }

    /// Bounds driver stalls independently of the Gradle test worker.
    private static void run(String platform, String backend) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-ea", "-Doruto.switchSmoke=true", "--enable-native-access=ALL-UNNAMED", "-jar",
                System.getProperty("oruto.demoJar"), "--platform=" + platform, "--backend=" + backend, "--smoke")
                .redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(90, TimeUnit.SECONDS));
            String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
            assertTrue(output.contains("Verified backend cpu"), output);
            assertTrue(output.contains("Verified backend " + backend), output);
            System.out.print(output);
        } finally {
            process.destroyForcibly();
        }
    }
}
