package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.example.gallery.BackendOption;
import org.glavo.oruto.example.gallery.DemoPresenter;
import org.glavo.oruto.example.gallery.OrutoGalleryMain;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.*;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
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
        assertSame(best, OrutoGalleryMain.selectPlatform("auto", candidates));
        assertSame(web, OrutoGalleryMain.selectPlatform("web", candidates));
    }

    /// Automatic fallback uses loopback, ephemeral port and mandatory authentication.
    @Test void safeFallbackAndOptOut() {
        var web = new Candidate("web", PlatformHostKind.WEB, 10, true);
        var candidates = List.<PlatformHostProvider>of(web, new Candidate("off", PlatformHostKind.NATIVE, 20, false));
        assertSame(web, OrutoGalleryMain.selectPlatform("auto", candidates));
        assertEquals(Map.of("web.host", "127.0.0.1", "web.port", "0", "web.requireAuth", "true"),
                OrutoGalleryMain.webOptions(new String[0]));
        assertThrows(IllegalStateException.class, () -> OrutoGalleryMain.selectPlatform("native-only", candidates));
    }

    /// Accepts wildcard bind hosts and explicit allowed origins while rejecting unknown web flags.
    @Test void webOptionsSupportsWildcardHostAndAllowedOrigins() {
        assertEquals(Map.of(
                        "web.host", "0.0.0.0",
                        "web.port", "8080",
                        "web.requireAuth", "true",
                        "web.allowedOrigins", "https://a.example,http://192.168.1.10:8080"),
                OrutoGalleryMain.webOptions(new String[]{
                        "--web-host=0.0.0.0",
                        "--web-port=8080",
                        "--web-allowed-origins=https://a.example,http://192.168.1.10:8080"
                }));
        assertThrows(IllegalArgumentException.class, () -> OrutoGalleryMain.webOptions(new String[]{"--web-unknown=1"}));
    }

    /// Enabling the shell pins the resolved loopback address and retains token authentication.
    @Test void localTerminalRequiresAuthenticatedLoopback() {
        String enable = "--enable-local-terminal";
        for (var host : List.of("127.0.0.1", "::1", "localhost")) {
            var options = OrutoGalleryMain.webOptions(new String[]{enable, "--web-host=" + host});
            String bound = options.get("web.host");
            assertTrue(java.net.InetAddress.ofLiteral(bound).isLoopbackAddress());
            assertEquals("true", options.get("web.requireAuth"));
        }
        for (var option : List.of("--web-host=0.0.0.0", "--web-host=::", "--web-host=192.0.2.1",
                "--web-no-auth", "--web-unix-socket=/tmp/gallery.sock", "--web-allowed-origins=https://example.org")) {
            assertThrows(IllegalArgumentException.class, () -> OrutoGalleryMain.webOptions(new String[]{enable, option}));
            assertThrows(IllegalArgumentException.class, () -> OrutoGalleryMain.webOptions(new String[]{option, enable}));
        }
    }

    /// Even on another OS native provider metadata must be readable without native access.
    @Test void servicesAreDiscoverable() {
        var hosts = ServiceLoader.load(PlatformHostProvider.class).stream().map(p -> p.get().id()).toList();
        assertTrue(hosts.containsAll(List.of("web", "win32", "xdg", "macos")), hosts.toString());
        assertTrue(ServiceLoader.load(GpuHalProvider.class).stream().anyMatch(p -> p.get().id().equals("d3d11")));
        assertTrue(ServiceLoader.load(GpuHalProvider.class).stream().anyMatch(p -> p.get().id().equals("vulkan")));
        assertTrue(ServiceLoader.load(GpuHalProvider.class).stream().anyMatch(p -> p.get().id().equals("metal")));
    }

    /// Supports explicit `--web-mode=webgl2` and exposes accurate WebGL2 and mixed labels.
    @Test void webModeWebGl2OptionsAndLabels() {
        assertEquals(Map.of(
                        "web.host", "127.0.0.1",
                        "web.port", "0",
                        "web.requireAuth", "true",
                        "web.mode", "webgl2"),
                OrutoGalleryMain.webOptions(new String[]{"--web-mode=webgl2"}));
        assertThrows(IllegalArgumentException.class,
                () -> OrutoGalleryMain.webOptions(new String[]{"--web-mode=invalid"}));
        assertEquals("WebGL2", BackendOption.of("webgl2").label());
        assertEquals("WebGPU + WebGL2", BackendOption.of("webgpu+webgl2").label());
        assertEquals("WebGPU", BackendOption.of("webgpu").label());
    }

    /// Remote WebGL2 device activates `webgl2` ID and label and toggles cleanly with `raster`.
    @Test void presenterTracksRemoteWebGl2BackendIdAndLabel() {
        var caps = new GpuCapabilities(GpuBackendKind.GLES3, 4096, false, true, "Browser WebGL2");
        var queue = new QueueKey(1L, 0);
        var swapchain = new GpuSwapchain() {
            @Override public int width() { return 64; }
            @Override public int height() { return 64; }
            @Override public GpuTextureFormat format() { return GpuTextureFormat.RGBA8_UNORM; }
            @Override public void resize(int width, int height) {}
            @Override public @Nullable GpuTexture acquireNextBackbuffer() { return null; }
            @Override public PresentationFeedback present(long commitVersion) {
                return new PresentationFeedback(1, commitVersion, 0, 0, 0);
            }
            @Override public void close() {}
        };
        var device = new GpuDevice() {
            @Override public long deviceGeneration() { return 1L; }
            @Override public QueueKey primaryQueue() { return queue; }
            @Override public GpuCapabilities capabilities() { return caps; }
            @Override public GpuBuffer createBuffer(GpuBufferDescriptor descriptor) { throw new UnsupportedOperationException(); }
            @Override public GpuTexture createTexture(GpuTextureDescriptor descriptor) { throw new UnsupportedOperationException(); }
            @Override public GpuSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
                return swapchain;
            }
            @Override public GpuCommandEncoder beginFrame() { throw new UnsupportedOperationException(); }
            @Override public long submit(GpuCommandEncoder encoder) { return 0; }
            @Override public long completedFence() { return 0; }
            @Override public boolean isLost() { return false; }
            @Override public void close() {}
        };
        var remote = new RemoteGpuCapability() {
            @Override public boolean isRemoteGpuReady() { return true; }
            @Override public GpuHal createRemoteGpuHal() {
                return new GpuHal() {
                    @Override public GpuDevice createDevice() { return device; }
                    @Override public String backendId() { return "webgpu"; }
                };
            }
            @Override public void setRemoteGpuStateListener(@Nullable Runnable listener) {}
        };
        assertEquals("webgl2", OrutoGalleryMain.availableBackends(false, remote, "webgl2").getFirst().id());
        assertEquals("webgpu", OrutoGalleryMain.availableBackends(false, remote, "auto").getFirst().id());
        try (var host = new VirtualOutputHost();
             var surface = host.createWindow(new org.glavo.oruto.spi.host.WindowDescriptor("Test", new Size(64, 64), true, true));
             var presenter = new DemoPresenter(surface, RenderResources.EMPTY, null, remote)) {
            var toWebGl2 = presenter.switchBackend("webgl2");
            assertTrue(toWebGl2.switched());
            assertEquals("webgl2", presenter.activeBackendId());
            assertEquals("WebGL2", presenter.activeBackendOption().label());

            var redundant = presenter.switchBackend("webgpu");
            assertFalse(redundant.switched());
            assertEquals("webgl2", presenter.activeBackendId());

            var toRaster = presenter.switchBackend("raster");
            assertTrue(toRaster.switched());
            assertEquals("raster", presenter.activeBackendId());

            var backToWebGl2 = presenter.switchBackend("auto");
            assertTrue(backToWebGl2.switched());
            assertEquals("webgl2", presenter.activeBackendId());
            assertEquals("WebGL2", presenter.activeBackendOption().label());
        }
    }
}
