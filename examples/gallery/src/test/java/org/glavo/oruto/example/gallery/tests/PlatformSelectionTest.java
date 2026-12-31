package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.example.gallery.BackendOption;
import org.glavo.oruto.example.gallery.DemoPresenter;
import org.glavo.oruto.example.gallery.OrutoGalleryMain;
import org.glavo.oruto.platform.web.WebListenAddress;
import org.glavo.oruto.platform.web.WebMirrorConfig;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.*;
import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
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

    /// A token and loopback binding suffice, including when trusted origins are configured.
    @Test void localTerminalDefaults() throws java.net.UnknownHostException {
        assertTrue(OrutoGalleryMain.localTerminalEnabled(null, null, false));
        assertTrue(OrutoGalleryMain.localTerminalEnabled(WebServerConfig.defaults(), null, false));
        assertTrue(OrutoGalleryMain.localTerminalEnabled(null, WebMirrorConfig.defaults(), false));
        var socket = new WebListenAddress.UnixDomain(java.nio.file.Path.of("gallery.sock"), true);
        var unix = WebServerConfig.builder().listenAddress(socket).build();
        assertFalse(OrutoGalleryMain.localTerminalEnabled(unix, null, false));
        assertTrue(OrutoGalleryMain.localTerminalEnabled(unix, null, true));
        for (var host : List.of("127.0.0.1", "::1", "localhost", "0.0.0.0", "::", "192.0.2.1")) {
            var address = new WebListenAddress.Tcp(InetAddress.getByName(host), 0);
            boolean loopback = List.of("127.0.0.1", "::1", "localhost").contains(host);
            for (boolean auth : List.of(true, false)) {
                var web = WebServerConfig.builder().listenAddress(address).requireAuthToken(auth)
                        .allowedOrigins(Set.of("https://example.org")).build();
                assertEquals(loopback && auth, OrutoGalleryMain.localTerminalEnabled(web, null, false), host);
                assertTrue(OrutoGalleryMain.localTerminalEnabled(web, null, true), host);
            }
            for (boolean interactive : List.of(true, false)) {
                var mirror = WebMirrorConfig.builder().listenAddress(address).allowInteractive(interactive).build();
                assertEquals(loopback, OrutoGalleryMain.localTerminalEnabled(null, mirror, false), host);
                assertTrue(OrutoGalleryMain.localTerminalEnabled(null, mirror, true), host);
                assertEquals(interactive, mirror.allowInteractive());
            }
        }
    }

    /// The shell override leaves listener settings intact, regardless of argument order.
    @Test void localTerminalOverride() {
        String enable = "--enable-local-terminal";
        for (var option : List.of("--web-host=0.0.0.0", "--web-no-auth", "--web-unix-socket=/tmp/gallery.sock",
                "--web-allowed-origins=https://example.org")) {
            var expected = OrutoGalleryMain.webOptions(new String[]{option});
            assertEquals(expected, OrutoGalleryMain.webOptions(new String[]{enable, option}));
            assertEquals(expected, OrutoGalleryMain.webOptions(new String[]{option, enable}));
        }
    }

    /// Even on another OS native provider metadata must be readable without native access.
    @Test void servicesAreDiscoverable() {
        var hosts = ServiceLoader.load(PlatformHostProvider.class).stream().map(p -> p.get().id()).toList();
        assertTrue(hosts.containsAll(List.of("web", "win32", "xdg", "macos")), hosts.toString());
        assertTrue(ServiceLoader.load(GPUBackendProvider.class).stream().anyMatch(p -> p.get().id().equals("d3d11")));
        assertTrue(ServiceLoader.load(GPUBackendProvider.class).stream().anyMatch(p -> p.get().id().equals("vulkan")));
        assertTrue(ServiceLoader.load(GPUBackendProvider.class).stream().anyMatch(p -> p.get().id().equals("metal")));
    }

    /// Supports explicit `--web-mode=webgl2` and exposes accurate WebGL2 and mixed labels.
    @Test void webModeWebGL2OptionsAndLabels() {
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
    @Test void presenterTracksRemoteWebGL2BackendIdAndLabel() {
        var caps = new GPUCapabilities(GPUBackendKind.GLES3, 4096, false, true, "Browser WebGL2", false);
        var queue = new QueueKey(1L, 0);
        var swapchain = new GPUSwapchain() {
            @Override public int width() { return 64; }
            @Override public int height() { return 64; }
            @Override public GPUTextureFormat format() { return GPUTextureFormat.RGBA8_UNORM; }
            @Override public void resize(int width, int height) {}
            @Override public @Nullable GPUTexture acquireNextBackbuffer() { return null; }
            @Override public PresentationFeedback present(long commitVersion) {
                return new PresentationFeedback(1, commitVersion, 0, 0, 0);
            }
            @Override public void close() {}
        };
        var device = new GPUDevice() {
            @Override public long deviceGeneration() { return 1L; }
            @Override public QueueKey primaryQueue() { return queue; }
            @Override public GPUCapabilities capabilities() { return caps; }
            @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) { throw new UnsupportedOperationException(); }
            @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) { throw new UnsupportedOperationException(); }
            @Override public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
                return swapchain;
            }
            @Override public GPUCommandEncoder beginFrame() { throw new UnsupportedOperationException(); }
            @Override public long submit(GPUCommandEncoder encoder) { return 0; }
            @Override public long completedFence() { return 0; }
            @Override public boolean isLost() { return false; }
            @Override public void close() {}
        };
        var remote = new RemoteGPUCapability() {
            @Override public boolean isRemoteGPUReady() { return true; }
            @Override public GPUBackend createRemoteGPUBackend() {
                return new GPUBackend() {
                    @Override public GPUDevice createDevice() { return device; }
                    @Override public String backendId() { return "webgpu"; }
                };
            }
            @Override public void setRemoteGPUStateListener(@Nullable Runnable listener) {}
        };
        assertEquals("webgl2", OrutoGalleryMain.availableBackends(false, remote, "webgl2").getFirst().id());
        assertEquals("webgpu", OrutoGalleryMain.availableBackends(false, remote, "auto").getFirst().id());
        try (var host = new VirtualOutputHost();
             var surface = host.createWindow(new org.glavo.oruto.spi.host.WindowDescriptor("Test", new Size(64, 64), true, true));
             var presenter = new DemoPresenter(surface, SceneRenderResources.EMPTY, null, remote)) {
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
