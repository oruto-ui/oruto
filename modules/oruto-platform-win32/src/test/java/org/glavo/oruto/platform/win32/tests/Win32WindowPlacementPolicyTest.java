package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.WindowPlacementCapability;
import java.lang.foreign.*;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Live Win32 verification of `WindowInitialPlacement` policies.
@NotNullByDefault
class Win32WindowPlacementPolicyTest {
    /// Only the child JVM needs native access to minimize the window without activating it.
    @Test void minimizedBounds() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "--module-path", System.getProperty("jdk.module.path"),
                "--enable-native-access=org.glavo.oruto.platform.win32,org.glavo.oruto.platform.win32.tests",
                "--illegal-native-access=deny",
                "--module", "org.glavo.oruto.platform.win32.tests/" + Win32WindowPlacementPolicyTest.class.getName())
                .redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    /// Placement must report the restored frame while the native window is minimized.
    @SuppressWarnings("restricted")
    public static void main(String[] args) throws Throwable {
        try (var host = new Win32PlatformHost();
             var arena = Arena.ofConfined();
             var window = host.createWindow(new WindowDescriptor("Minimize", new Size(320, 200), true, true,
                     WindowInitialPlacement.at(80, 60)))) {
            var placement = Objects.requireNonNull(window.queryCapability(WindowPlacementCapability.class));
            var hwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var bounds = placement.screenBounds();
            var show = Linker.nativeLinker().downcallHandle(
                    SymbolLookup.libraryLookup("user32.dll", arena).find("ShowWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
            show.invoke(MemorySegment.ofAddress(hwnd), 7); // SW_SHOWMINNOACTIVE
            assertEquals(SurfaceLifecycleState.OCCLUDED, window.lifecycleState());
            assertEquals(bounds, placement.screenBounds());
        }
    }

    /// Verifies `CENTER_PRIMARY`, `CENTER_CURSOR_DISPLAY`, `at(120, 90)`, and `SYSTEM_DEFAULT` on Windows.
    @Test void verifiesInitialPlacementPolicies() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var displays = Objects.requireNonNull(host.queryCapability(DisplayTopologyCapability.class)).displays();
            var primary = displays.stream().filter(DisplayInfo::primary).findFirst().orElseThrow();
            var primaryWork = primary.logicalWorkArea();
            var size = new Size(480, 320);

            try (var centeredPrimary = host.createWindow(new WindowDescriptor("Primary", size, true, true,
                    WindowInitialPlacement.CENTER_PRIMARY))) {
                var bounds = Objects.requireNonNull(centeredPrimary.queryCapability(WindowPlacementCapability.class))
                        .screenBounds();
                assertTrue(bounds.y() >= primaryWork.y() - 2f, "top=" + bounds.y() + " workTop=" + primaryWork.y());
                assertEquals(primaryWork.centerX(), bounds.centerX(), 2f, bounds.toString());
                assertEquals(primaryWork.centerY(), bounds.centerY(), 2f, bounds.toString());
            }

            try (var centeredCursor = host.createWindow(new WindowDescriptor("Cursor", size, true, true,
                    WindowInitialPlacement.CENTER_CURSOR_DISPLAY))) {
                var bounds = Objects.requireNonNull(centeredCursor.queryCapability(WindowPlacementCapability.class))
                        .screenBounds();
                var owner = displays.stream()
                        .filter(d -> d.logicalBounds().contains(bounds.centerX(), bounds.centerY()))
                        .findFirst().orElse(primary);
                var work = owner.logicalWorkArea();
                assertTrue(bounds.y() >= work.y() - 2f, "top=" + bounds.y() + " workTop=" + work.y());
                assertEquals(work.centerX(), bounds.centerX(), 2f, bounds.toString());
                assertEquals(work.centerY(), bounds.centerY(), 2f, bounds.toString());
            }

            try (var explicit = host.createWindow(new WindowDescriptor("Explicit", size, true, true,
                    WindowInitialPlacement.at(120f, 90f)))) {
                var bounds = Objects.requireNonNull(explicit.queryCapability(WindowPlacementCapability.class))
                        .screenBounds();
                assertEquals(120f, bounds.x(), 2f, bounds.toString());
                assertEquals(90f, bounds.y(), 2f, bounds.toString());
            }

            try (var system = host.createWindow(new WindowDescriptor("System", size, true, true,
                    WindowInitialPlacement.SYSTEM_DEFAULT))) {
                assertNotNull(system.queryCapability(WindowPlacementCapability.class));
            }
        }
    }
}
