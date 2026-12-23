package cloud.oruto.demo.tests;

import cloud.oruto.demo.OrutoDemoMain;
import cloud.oruto.spi.gpu.GpuHalProvider;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.spi.host.PlatformHostKind;
import cloud.oruto.spi.host.PlatformHostProvider;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Application-owned fallback policy and service registrations.
@NotNullByDefault
final class PlatformSelectionTest {
    /// Selection must not initialize a host.
    @NotNullByDefault
    private record Candidate(String id, PlatformHostKind kind, int priority, boolean isAvailable)
            implements PlatformHostProvider {
        /// Fails if discovery starts a listener or window.
        @Override public PlatformHost create(@Unmodifiable Map<String, String> options) {
            throw new AssertionError("Unexpected provider initialization");
        }
    }

    /// Native platforms win regardless of web priority unless explicitly overridden.
    @Test void nativePriorityAndExplicitChoice() {
        var web = new Candidate("web", PlatformHostKind.WEB, 300, true);
        var best = new Candidate("best", PlatformHostKind.NATIVE, 200, true);
        var candidates = List.<PlatformHostProvider>of(web, new Candidate("other", PlatformHostKind.NATIVE, 10, true), best);
        assertSame(best, OrutoDemoMain.selectPlatform("auto", candidates));
        assertSame(web, OrutoDemoMain.selectPlatform("web", candidates));
    }

    /// Automatic fallback uses loopback, ephemeral port and mandatory authentication.
    @Test void safeFallbackAndOptOut() {
        var web = new Candidate("web", PlatformHostKind.WEB, 10, true);
        var candidates = List.<PlatformHostProvider>of(web, new Candidate("off", PlatformHostKind.NATIVE, 20, false));
        assertSame(web, OrutoDemoMain.selectPlatform("auto", candidates));
        assertEquals(Map.of("web.host", "127.0.0.1", "web.port", "0", "web.requireAuth", "true"),
                OrutoDemoMain.webOptions(new String[0]));
        assertThrows(IllegalStateException.class, () -> OrutoDemoMain.selectPlatform("native-only", candidates));
    }

    /// Even on another OS native provider metadata must be readable without native access.
    @Test void servicesAreDiscoverable() {
        var hosts = ServiceLoader.load(PlatformHostProvider.class).stream().map(p -> p.get().id()).toList();
        assertTrue(hosts.containsAll(List.of("web", "win32", "xdg", "macos")), hosts.toString());
        assertTrue(ServiceLoader.load(GpuHalProvider.class).stream().anyMatch(p -> p.get().id().equals("d3d11")));
        assertTrue(ServiceLoader.load(GpuHalProvider.class).stream().anyMatch(p -> p.get().id().equals("vulkan")));
        assertTrue(ServiceLoader.load(GpuHalProvider.class).stream().anyMatch(p -> p.get().id().equals("metal")));
    }
}
