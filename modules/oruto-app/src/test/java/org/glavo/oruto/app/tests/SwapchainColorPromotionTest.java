package org.glavo.oruto.app.tests;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.app.SwapchainColorController;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.resource.SceneColorConfig;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GpuBackendKind;
import org.glavo.oruto.spi.gpu.GpuSwapchain;
import org.glavo.oruto.spi.gpu.GpuTexture;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.gpu.SwapchainColorCapability;
import org.glavo.oruto.spi.gpu.SwapchainColorMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies on-demand swapchain promotion, white-level scaling, hysteresis, and fallback behavior.
@NotNullByDefault
final class SwapchainColorPromotionTest {
    /// Builds a minimal scene whose background determines its color-gamut and HDR flags.
    private static Scene scene(Color background) {
        return Scene.of(1L, new Size(64, 64), 1f, background, new DisplayListNode(1L, Point.ZERO, DisplayList.EMPTY));
    }

    /// Pure SDR scenes never promote even when both display and swapchain support P3 and HDR.
    @Test
    void sdrSceneNeverPromotesOnHdrDisplay() {
        var swapchain = new MockSwapchain(EnumSet.allOf(SwapchainColorMode.class));
        var config = new AtomicReference<@Nullable SceneColorConfig>();
        var controller = new SwapchainColorController(100L, () -> 0L, null, null);
        controller.configure(DisplayColorSpace.DISPLAY_P3, 3.0f, 240f,
                ColorManagementPolicy.MANAGED, ToneMappingMode.BT2408);

        boolean switched = controller.prepareFrame(
                GpuBackendKind.METAL, false, swapchain, config::set, scene(Color.WHITE));

        assertFalse(switched);
        assertEquals(0, swapchain.modeCalls.size());
        assertEquals(SwapchainColorMode.SDR_SRGB, swapchain.activeMode());
        assertEquals(DisplayColorSpace.SRGB, config.get().targetColorSpace());
        assertEquals(1.0f, config.get().targetHeadroom());
        assertEquals(1.0f, config.get().sdrWhiteScale());
    }

    /// Wide-gamut P3 scenes choose Display P3 directly where supported and scRGB on Windows D3D11.
    @Test
    void wideGamutSceneUsesP3OrWindowsScRgb() {
        Scene p3Scene = scene(Color.of(ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f));
        var config = new AtomicReference<@Nullable SceneColorConfig>();

        var metalSwapchain = new MockSwapchain(EnumSet.of(
                SwapchainColorMode.SDR_SRGB, SwapchainColorMode.WIDE_GAMUT_P3, SwapchainColorMode.HDR_SCRGB_LINEAR));
        var metalController = new SwapchainColorController(100L, () -> 0L, null, null);
        metalController.configure(DisplayColorSpace.DISPLAY_P3, 1.0f, 203f,
                ColorManagementPolicy.MANAGED, ToneMappingMode.BT2408);
        assertTrue(metalController.prepareFrame(
                GpuBackendKind.METAL, false, metalSwapchain, config::set, p3Scene));
        assertEquals(SwapchainColorMode.WIDE_GAMUT_P3, metalSwapchain.activeMode());
        assertEquals(DisplayColorSpace.DISPLAY_P3, config.get().targetColorSpace());
        assertEquals(1.0f, config.get().targetHeadroom());
        assertEquals(1.0f, config.get().sdrWhiteScale());

        var d3dSwapchain = new MockSwapchain(EnumSet.of(
                SwapchainColorMode.SDR_SRGB, SwapchainColorMode.HDR_SCRGB_LINEAR));
        var d3dController = new SwapchainColorController(100L, () -> 0L, null, null);
        d3dController.configure(DisplayColorSpace.DISPLAY_P3, 1.0f, 240f,
                ColorManagementPolicy.MANAGED, ToneMappingMode.BT2408);
        assertTrue(d3dController.prepareFrame(
                GpuBackendKind.D3D11, true, d3dSwapchain, config::set, p3Scene));
        assertEquals(SwapchainColorMode.HDR_SCRGB_LINEAR, d3dSwapchain.activeMode());
        assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, config.get().targetColorSpace());
        assertEquals(1.0f, config.get().targetHeadroom());
        assertEquals(240f / 80f, config.get().sdrWhiteScale(), 1e-5f);
    }

    /// HDR scenes promote immediately and scale scRGB white luminance only on Windows D3D11/Vulkan.
    @Test
    void hdrSceneAppliesPlatformWhiteScale() {
        Scene hdrScene = scene(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 2.5f, 2.5f, 1f));
        var config = new AtomicReference<@Nullable SceneColorConfig>();

        var winVkSwapchain = new MockSwapchain(EnumSet.of(
                SwapchainColorMode.SDR_SRGB, SwapchainColorMode.HDR_SCRGB_LINEAR));
        var winVkController = new SwapchainColorController(100L, () -> 0L, null, null);
        winVkController.configure(DisplayColorSpace.EXTENDED_LINEAR_SRGB, 3.0f, 200f,
                ColorManagementPolicy.MANAGED, ToneMappingMode.BT2408);
        assertTrue(winVkController.prepareFrame(
                GpuBackendKind.VULKAN, true, winVkSwapchain, config::set, hdrScene));
        assertEquals(200f / 80f, config.get().sdrWhiteScale(), 1e-5f);
        assertEquals(3.0f, config.get().targetHeadroom());

        var webSwapchain = new MockSwapchain(EnumSet.of(
                SwapchainColorMode.SDR_SRGB, SwapchainColorMode.HDR_SCRGB_LINEAR));
        var webController = new SwapchainColorController(100L, () -> 0L, null, null);
        webController.configure(DisplayColorSpace.EXTENDED_LINEAR_SRGB, 3.0f, 200f,
                ColorManagementPolicy.MANAGED, ToneMappingMode.BT2408);
        assertTrue(webController.prepareFrame(
                GpuBackendKind.WEBGPU, true, webSwapchain, config::set, hdrScene));
        assertEquals(1.0f, config.get().sdrWhiteScale());
    }

    /// Demotion waits behind the 2-second deadline and cancels cleanly if HDR content returns.
    @Test
    void demotionUsesHysteresisAndCancelsOnHdrReturn() {
        var now = new AtomicLong(1_000L);
        var scheduled = new ArrayList<Long>();
        var modes = new ArrayList<SwapchainColorMode>();
        var swapchain = new MockSwapchain(EnumSet.of(
                SwapchainColorMode.SDR_SRGB, SwapchainColorMode.HDR_SCRGB_LINEAR));
        var controller = new SwapchainColorController(
                SwapchainColorController.DEFAULT_DEMOTION_DELAY_NANOS, now::get, scheduled::add, modes::add);
        controller.configure(DisplayColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 203f,
                ColorManagementPolicy.MANAGED, ToneMappingMode.BT2408);
        var config = new AtomicReference<@Nullable SceneColorConfig>();
        Scene hdrScene = scene(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 2.0f, 1.5f, 1.0f, 1f));
        Scene sdrScene = scene(Color.WHITE);

        assertTrue(controller.prepareFrame(GpuBackendKind.METAL, false, swapchain, config::set, hdrScene));
        assertEquals(List.of(SwapchainColorMode.HDR_SCRGB_LINEAR), modes);

        // Switching to SDR arms the deadline once without demoting immediately.
        assertFalse(controller.prepareFrame(GpuBackendKind.METAL, false, swapchain, config::set, sdrScene));
        assertEquals(SwapchainColorMode.HDR_SCRGB_LINEAR, swapchain.activeMode());
        assertEquals(1, scheduled.size());
        assertEquals(1_000L + SwapchainColorController.DEFAULT_DEMOTION_DELAY_NANOS, scheduled.getFirst());

        // Returning before deadline cancels demotion.
        now.addAndGet(500_000_000L);
        assertFalse(controller.prepareFrame(GpuBackendKind.METAL, false, swapchain, config::set, hdrScene));
        assertEquals(SwapchainColorMode.HDR_SCRGB_LINEAR, swapchain.activeMode());

        // Second SDR spell arms a new deadline and demotes only once elapsed.
        assertFalse(controller.prepareFrame(GpuBackendKind.METAL, false, swapchain, config::set, sdrScene));
        assertEquals(2, scheduled.size());
        now.addAndGet(SwapchainColorController.DEFAULT_DEMOTION_DELAY_NANOS - 1L);
        assertFalse(controller.prepareFrame(GpuBackendKind.METAL, false, swapchain, config::set, sdrScene));
        assertEquals(SwapchainColorMode.HDR_SCRGB_LINEAR, swapchain.activeMode());

        now.addAndGet(1L);
        assertTrue(controller.prepareFrame(GpuBackendKind.METAL, false, swapchain, config::set, sdrScene));
        assertEquals(SwapchainColorMode.SDR_SRGB, swapchain.activeMode());
        assertEquals(List.of(SwapchainColorMode.HDR_SCRGB_LINEAR, SwapchainColorMode.SDR_SRGB), modes);
    }

    /// Failed mode switches fall back to HDR_PQ10 and remember rejected modes without thrashing.
    @Test
    void failedPromotionFallsBackAndCachesRejections() {
        Scene hdrScene = scene(Color.of(ColorSpace.EXTENDED_LINEAR_SRGB, 2.5f, 2.5f, 2.5f, 1f));
        var config = new AtomicReference<@Nullable SceneColorConfig>();

        var pqSwapchain = new MockSwapchain(EnumSet.of(
                SwapchainColorMode.SDR_SRGB, SwapchainColorMode.HDR_SCRGB_LINEAR, SwapchainColorMode.HDR_PQ10));
        pqSwapchain.reject(SwapchainColorMode.HDR_SCRGB_LINEAR);
        var controller = new SwapchainColorController(100L, () -> 0L, null, null);
        controller.configure(DisplayColorSpace.REC_2020, 4.0f, 203f,
                ColorManagementPolicy.MANAGED, ToneMappingMode.BT2408);

        assertTrue(controller.prepareFrame(GpuBackendKind.VULKAN, false, pqSwapchain, config::set, hdrScene));
        assertEquals(SwapchainColorMode.HDR_PQ10, pqSwapchain.activeMode());
        assertTrue(config.get().pqOutput());
        assertEquals(DisplayColorSpace.REC_2020, config.get().targetColorSpace());

        // Subsequent frame does not retry the rejected scRGB mode.
        int calls = pqSwapchain.modeCalls.size();
        assertFalse(controller.prepareFrame(GpuBackendKind.VULKAN, false, pqSwapchain, config::set, hdrScene));
        assertEquals(calls, pqSwapchain.modeCalls.size());

        // When every elevated mode fails, stay cleanly on SDR without retrying.
        var allFail = new MockSwapchain(EnumSet.of(
                SwapchainColorMode.SDR_SRGB, SwapchainColorMode.HDR_SCRGB_LINEAR, SwapchainColorMode.HDR_PQ10));
        allFail.reject(SwapchainColorMode.HDR_SCRGB_LINEAR);
        allFail.reject(SwapchainColorMode.HDR_PQ10);
        assertFalse(controller.prepareFrame(GpuBackendKind.VULKAN, false, allFail, config::set, hdrScene));
        assertEquals(SwapchainColorMode.SDR_SRGB, allFail.activeMode());
        assertFalse(config.get().pqOutput());
        int failCalls = allFail.modeCalls.size();
        assertFalse(controller.prepareFrame(GpuBackendKind.VULKAN, false, allFail, config::set, hdrScene));
        assertEquals(failCalls, allFail.modeCalls.size());
    }

    /// Minimal swapchain double exposing configurable mode support and forced rejections.
    @NotNullByDefault
    private static final class MockSwapchain implements GpuSwapchain, SwapchainColorCapability {
        /// Supported modes advertised by {@link #supportsMode}.
        private final Set<SwapchainColorMode> supported;
        /// Modes whose {@link #setMode} call returns false.
        private final Set<SwapchainColorMode> rejected = EnumSet.noneOf(SwapchainColorMode.class);
        /// Recorded {@link #setMode} requests.
        final List<SwapchainColorMode> modeCalls = new ArrayList<>();
        /// Currently active mode.
        private SwapchainColorMode active = SwapchainColorMode.SDR_SRGB;

        /// Creates a swapchain supporting {@code supported}.
        MockSwapchain(Set<SwapchainColorMode> supported) {
            this.supported = EnumSet.copyOf(supported);
        }

        /// Marks {@code mode} to fail reconfiguration.
        void reject(SwapchainColorMode mode) {
            rejected.add(mode);
        }

        @Override public int width() { return 64; }
        @Override public int height() { return 64; }
        @Override public GpuTextureFormat format() {
            return switch (active) {
                case HDR_SCRGB_LINEAR -> GpuTextureFormat.RGBA16_FLOAT;
                case HDR_PQ10 -> GpuTextureFormat.RGB10A2_UNORM;
                default -> GpuTextureFormat.BGRA8_UNORM;
            };
        }
        @Override public void resize(int width, int height) {}
        @Override public @Nullable GpuTexture acquireNextBackbuffer() { return null; }
        @Override public PresentationFeedback present(long commitVersion) {
            throw new UnsupportedOperationException();
        }
        @Override public void close() {}
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == SwapchainColorCapability.class ? type.cast(this) : null;
        }
        @Override public boolean supportsMode(SwapchainColorMode mode) { return supported.contains(mode); }
        @Override public SwapchainColorMode activeMode() { return active; }
        @Override public boolean setMode(SwapchainColorMode mode) {
            modeCalls.add(mode);
            if (!supported.contains(mode) || rejected.contains(mode)) return false;
            active = mode;
            return true;
        }
    }
}
