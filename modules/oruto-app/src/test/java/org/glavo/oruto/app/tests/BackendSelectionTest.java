package org.glavo.oruto.app.tests;

import org.glavo.oruto.app.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackendProvider;
import org.glavo.oruto.gpu.web.WebGPUDevice;
import org.glavo.oruto.gpu.web.WebGPUTransport;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.glavo.oruto.platform.win32.Win32PlatformHostProvider;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/// Backend policy tests using deterministic adapters and a virtual window.
@NotNullByDefault
public class BackendSelectionTest {
    /// Logical and physical dimensions.
    private static final Size SIZE = new Size(64, 48);

    /// No desktop session is needed for discovery.
    @Test void environment() {
        var env = HostEnvironmentInfo.current();
        assertFalse(env.osName().isBlank());
        assertFalse(env.arch().isBlank());
        assertEquals(System.getProperty("os.arch").contains("64") || env.arch().equals("s390x")
                || env.arch().equals("sparcv9"), env.sixtyFourBit());
        assertTrue(env.availableProcessors() > 0);
        assertTrue(env.maxHeapBytes() > 0);
    }

    /// Indexed adapters discovered through the test service descriptor.
    @NotNullByDefault
    public static final class Adapters implements GPUBackendProvider {
        /// Stable alias for testing GL selection.
        @Override public String id() { return "opengl"; }
        /// Synthetic backend.
        @Override public GPUBackendKind kind() { return GPUBackendKind.MOCK; }
        /// Lower priority than native providers.
        @Override public int priority() { return 0; }
        /// Hardware independent.
        @Override public boolean isAvailable() { return true; }
        /// Builds a descriptor in this provider's namespace.
        private GPUAdapterInfo adapter(int index, String name, GPUAdapterKind type) {
            return new GPUAdapterInfo(id(), kind(), index, name, 0, index, type, 0, null, index == 0);
        }
        /// Includes unsupported and deny-listed devices.
        @Override public @Unmodifiable List<GPUAdapterInfo> enumerateAdapters(NativeSurfaceKind surface) {
            return List.of(adapter(0, "integrated", GPUAdapterKind.INTEGRATED),
                    adapter(1, "software", GPUAdapterKind.SOFTWARE),
                    adapter(2, "broken", GPUAdapterKind.DISCRETE),
                    adapter(3, "dedicated", GPUAdapterKind.DISCRETE));
        }
        /// Uses the first adapter by default.
        @Override public GPUBackend create() { return create(0); }
        /// Exposes the selected index without opening a device.
        @Override public GPUBackend create(int index) { return new Failed("adapter-" + index); }
    }

    /// Selector results preserve ordering and carry adapter indices into device creation.
    @Test void adapters() {
        var env = HostEnvironmentInfo.current();
        var kind = NativeSurfaceKind.UNKNOWN;
        var config = AppLaunchConfig.builder("Test", SIZE).gpuSelector((all, surface, info) -> {
            assertSame(env, info);
            assertEquals(kind, surface);
            assertThrows(UnsupportedOperationException.class, all::clear);
            return all.stream().filter(a -> a.backendKind() == GPUBackendKind.MOCK)
                    .filter(a -> !a.isSoftware() && !a.name().equals("broken"))
                    .sorted(Comparator.comparing(GPUAdapterInfo::isDiscrete).reversed()).toList();
        });
        assertEquals(List.of("adapter-3", "adapter-0"), OrutoApp.selectGPUChain(config.build(), kind, env)
                .stream().map(GPUBackend::backendId).toList());
        assertTrue(OrutoApp.selectGPUChain(config.gpuSelector((all, s, e) -> List.of()).build(), kind, env).isEmpty());
        assertEquals(4, OrutoApp.selectGPUChain(config.backendFallbackOrder(List.of("gl", "opengl")).build(),
                kind, env).size());
        assertTrue(OrutoApp.selectGPUChain(config.backendFallbackOrder(List.of("cpu", "gl")).build(), kind, env).isEmpty());
        assertThrows(IllegalStateException.class, () -> OrutoApp.selectGPUChain(
                config.gpuSelector(null).backend("missing").build(), kind, env));
    }

    /// Selects a real DXGI adapter and submits a frame to an invisible native window.
    @Test void nativeAdapter() {
        var platform = new Win32PlatformHostProvider();
        var provider = new D3D11GPUBackendProvider();
        Assumptions.assumeTrue(platform.isAvailable() && provider.isAvailable());
        var surface = NativeSurfaceKind.WIN32_HWND;
        var adapters = provider.enumerateAdapters(surface);
        var chosen = adapters.stream().filter(adapter -> !adapter.isSoftware()).findFirst().orElse(adapters.getFirst());
        var config = AppLaunchConfig.builder("Native", SIZE).gpuSelector((all, kind, env) -> {
            assertEquals(surface, kind);
            return all.stream().filter(adapter -> adapter.backendKind() == GPUBackendKind.D3D11)
                    .sorted(Comparator.comparing(GPUAdapterInfo::isSoftware)).limit(1).toList();
        }).build();
        var candidates = OrutoApp.selectGPUChain(config, surface, HostEnvironmentInfo.current());
        assertEquals(1, candidates.size());
        try (var device = candidates.getFirst().createDevice()) {
            assertEquals(chosen.name(), device.capabilities().adapterName());
        }
        var scene = Scene.of(1, SIZE, 1, Color.BLACK,
                new DisplayListNode(1, Point.ZERO, DisplayList.record(canvas -> {})));
        try (var host = platform.create();
             var window = host.createWindow(config.windowDescriptor());
             var presenter = new AppPresenter(window, SceneRenderResources.EMPTY, null, 0, candidates)) {
            assertTrue(presenter.present(window, scene, (Rect) null));
            assertTrue(presenter.isUsingGPU());
            assertEquals(chosen.backendId(), presenter.activeBackendId().peek());
        }
    }

    /// Device allocation failure before a swapchain exists.
    @NotNullByDefault
    private record Failed(String backendId) implements GPUBackend {
        /// Always fails on the presentation thread.
        @Override public GPUDevice createDevice() { throw new IllegalStateException("Device unavailable"); }
    }

    /// In-memory GPU transport that acknowledges complete command streams immediately.
    @NotNullByDefault
    private static final class Canvas implements GPUBackend, WebGPUTransport {
        /// Target window.
        private final Surface surface;
        /// Completed frames.
        private int frames;
        /// Retired generations.
        private int releases;
        /// Injects device loss at acquisition.
        private boolean lost;
        /// Binds this transport to the test surface.
        Canvas(Surface surface) { this.surface = surface; }
        /// Identifies the successful candidate.
        @Override public String backendId() { return "webgpu"; }
        /// Target swapchain.
        @Override public Surface surface() { return surface; }
        /// Encodes real commands without a GPU.
        @Override public GPUDevice createDevice() {
            return new WebGPUDevice(this, 4096, GPUTextureFormat.BGRA8_UNORM, 0,
                    GPUBackendKind.WEBGPU, "Browser WebGPU");
        }
        /// Grants a frame while the connection is live.
        @Override public boolean acquire(WebGPUDevice device) {
            if (lost) throw new GPUDeviceLostException("Lost");
            return true;
        }
        /// Completes one frame.
        @Override public void send(WebGPUDevice device, long fence, byte @Unmodifiable [] packet) {
            frames++;
            device.complete(fence);
        }
        /// Counts retired generations.
        @Override public void release(WebGPUDevice device) { releases++; }
    }

    /// Both startup failure and later device loss retry the same frame before CPU fallback.
    @Test void presentation() {
        var scene = Scene.of(1, SIZE, 1, Color.BLACK,
                new DisplayListNode(1, new Point(0, 0), DisplayList.record(canvas -> {})));
        try (var host = new VirtualOutputHost();
             var surface = host.createWindow(new WindowDescriptor("Test", SIZE, true, true))) {
            var first = new Canvas(surface);
            var second = new Canvas(surface);
            try (var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY, null, 0,
                    List.of(new Failed("broken"), first, second))) {
                assertTrue(presenter.present(surface, scene, (Rect) null));
                assertEquals(1, first.frames);
                assertEquals("webgpu", presenter.activeBackendId().peek());
                assertTrue(presenter.isUsingGPU());
                first.lost = true;
                assertTrue(presenter.present(surface, scene, (Rect) null));
                assertEquals(1, first.releases);
                assertEquals(1, second.frames);
                assertTrue(presenter.isUsingGPU());
            }
            assertEquals(1, second.releases);
            try (var presenter = new AppPresenter(surface, SceneRenderResources.EMPTY, null, 0,
                    List.of(new Failed("one"), new Failed("two")))) {
                assertTrue(presenter.present(surface, scene, (Rect) null));
                assertEquals("cpu", presenter.currentBackendId());
                assertFalse(presenter.isUsingGPU());
                assertEquals(1, surface.presentedFrameCount());
                assertEquals(64 * 48 * 4, surface.lastPresentedPixels().byteSize());
            }
        }
    }

    /// Host selection and codec registration run before the root builder.
    @Test void application() throws Exception {
        var provider = new PlatformHostProvider() {
            /// Custom platform ID.
            @Override public String id() { return "test"; }
            /// Requests merged web settings.
            @Override public PlatformHostKind kind() { return PlatformHostKind.WEB; }
            /// No discovery competition.
            @Override public int priority() { return 0; }
            /// Works without hardware.
            @Override public boolean isAvailable() { return true; }
            /// Checks the immutable provider settings.
            @Override public PlatformHost create(@Unmodifiable Map<String, String> options) {
                assertEquals(Map.of("custom", "1", "web.port", "8080"), options);
                return new VirtualOutputHost();
            }
        };
        var codec = new ImageEncoder() {
            /// Replaces the built-in writer.
            @Override public ImageFormat format() { return ImageFormat.PNG; }
            /// This smoke test never exports a preview.
            @Override public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) {
                fail("Unexpected image export");
            }
        };
        var config = AppLaunchConfig.builder("Test", SIZE).smoke(true)
                .platformSelector((available, env) -> provider)
                .platformOptions(Map.of("web.port", "1")).platformOption("custom", "1")
                .parseArgs(new String[]{"--web-port=8080"})
                .controllerPolicy(ControllerSelectionPolicy.disabled())
                .imageCodecConfigurer(codecs -> codecs.register(codec)).build();
        OrutoApp.run(config, ctx -> {
            assertNull(ctx.primaryWindow().session().controllerCapability());
            assertFalse(Objects.requireNonNull(ctx.platformHost().queryCapability(VirtualControllerCapability.class)).hasListener());
            assertSame(codec, ctx.assets().codecs().findEncoder(ImageFormat.PNG));
            assertThrows(IllegalStateException.class, () -> ctx.assets().codecs().register(codec));
            return BoxWidget.create();
        });
    }

    /// Creates an isolated window on the same virtual controller stream.
    private static WindowHostSession session(VirtualOutputHost host, ControllerSelectionPolicy policy) {
        var window = host.createWindow(new WindowDescriptor("Test", SIZE, true, true));
        return new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE, policy);
    }

    /// Policies resolving to the same capability share one listener through the last enabled window.
    @Test void sharing() {
        try (var host = new VirtualOutputHost();
             var disabled = session(host, ControllerSelectionPolicy.disabled())) {
            var driver = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            assertNull(disabled.controllerCapability());
            assertFalse(driver.hasListener());
            try (var local = session(host, ControllerSelectionPolicy.hostOnly())) {
                assertSame(driver, local.controllerCapability());
                try (var other = session(host, ControllerSelectionPolicy.selecting((available, env) -> null))) {
                    assertSame(driver, other.controllerCapability());
                    assertTrue(driver.hasListener());
                }
                assertTrue(driver.hasListener());
            }
            assertFalse(driver.hasListener());
        }
    }

    /// Custom input overrides a native capability without replacing unrelated windows' listeners.
    @Test void controllers() throws Exception {
        var driver = new VirtualControllerCapability(System::nanoTime);
        var choices = new AtomicInteger();
        var policy = ControllerSelectionPolicy.selecting((providers, env) -> {
            choices.incrementAndGet();
            return new ControllerProvider() {
                /// Application driver ID.
                @Override public String id() { return "custom"; }
                /// Explicit selection ignores priority.
                @Override public int priority() { return 0; }
                /// Always available.
                @Override public boolean isAvailable() { return true; }
                /// Injected test driver.
                @Override public ControllerCapability create(HostEventLoop loop) { return driver; }
            };
        });
        OrutoApp.runHeadless(AppLaunchConfig.builder("Test", SIZE).controllerPolicy(policy).build(),
                ctx -> BoxWidget.create(), ctx -> {
                    assertSame(driver, ctx.primaryWindow().session().controllerCapability());
                    assertTrue(driver.hasListener());
                    assertFalse(Objects.requireNonNull(ctx.platformHost().queryCapability(VirtualControllerCapability.class)).hasListener());
                });
        assertEquals(1, choices.get());
        assertFalse(driver.hasListener());
    }
}
