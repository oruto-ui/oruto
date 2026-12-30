package org.glavo.oruto.core.tests;

import java.util.List;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies reactive display color-space and HDR headroom propagation into [Environment].
@NotNullByDefault
final class DisplayColorEnvironmentTest {
    /// Updating monitor topology updates [Environment#DISPLAY_COLOR_SPACE] and [Environment#HDR_HEADROOM].
    @Test
    void updatesDisplayColorAndHeadroomReactively() {
        var sdr = DisplayCapabilities.DEFAULT;
        var hdr = new DisplayCapabilities(120f, DisplaySubpixelOrder.NONE,
                DisplayColorSpace.EXTENDED_LINEAR_SRGB, 3.0f, DisplayMedium.OLED, 160f);
        var host = new ColorTestHost(sdr);
        var ui = new UIRuntime();
        var root = BoxWidget.create().width(100f).height(100f);
        SurfacePresenter presenter = (Surface _, Scene _, @Nullable Rect _) -> true;

        try (var session = new WindowHostSession(host, host, ui, presenter,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(root);
            assertEquals(DisplayColorSpace.SRGB, root.environment().get(Environment.DISPLAY_COLOR_SPACE));
            assertEquals(1.0f, root.environment().get(Environment.HDR_HEADROOM));
            assertEquals(ColorManagementPolicy.MANAGED, root.environment().get(Environment.COLOR_MANAGEMENT_POLICY));
            assertEquals(ToneMappingMode.BT2408, root.environment().get(Environment.TONE_MAPPING_MODE));

            host.updateCapabilities(hdr);
            session.commit();
            assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB,
                    root.environment().get(Environment.DISPLAY_COLOR_SPACE));
            assertEquals(3.0f, root.environment().get(Environment.HDR_HEADROOM));

            // Base environment updates must preserve host-owned display color bindings.
            var merged = Environment.mergeSurfaceOverrides(Environment.empty(), root.environment());
            assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, merged.get(Environment.DISPLAY_COLOR_SPACE));
            assertEquals(3.0f, merged.get(Environment.HDR_HEADROOM));
        }
    }

    /// Minimal inline host with mutable display capabilities.
    @NotNullByDefault
    private static final class ColorTestHost implements PlatformHost, WindowSurface, HostEventLoop,
            DisplayTopologyCapability {
        private final Thread owner = Thread.currentThread();
        private @Unmodifiable List<DisplayInfo> displays;
        private @Nullable Runnable listener;

        ColorTestHost(DisplayCapabilities capabilities) {
            this.displays = List.of(display(capabilities));
        }

        void updateCapabilities(DisplayCapabilities next) {
            displays = List.of(display(next));
            if (listener != null) listener.run();
        }

        private static DisplayInfo display(DisplayCapabilities capabilities) {
            var bounds = new Rect(0, 0, 320, 240);
            return new DisplayInfo(1L, "Primary", true, bounds, bounds, new IntRect(0, 0, 320, 240), 1f, capabilities);
        }

        @Override public String name() { return "color-env-test"; }
        @Override public HostEventLoop eventLoop() { return this; }
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return this; }
        @Override public long nanoTime() { return System.nanoTime(); }
        @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }
        @Override public void post(Runnable task) { task.run(); }
        @Override public void wakeUp() {}
        @Override public void runLoop() {}
        @Override public void requestExit() {}
        @Override public long surfaceId() { return 1L; }
        @Override public long surfaceGeneration() { return 1L; }
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(320, 240), new IntSize(320, 240), 1f, Rect.EMPTY);
        }
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void requestWakeup() {}
        @Override public void setTitle(String title) {}
        @Override public void setVisible(boolean visible) {}
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
            throw new UnsupportedOperationException();
        }
        @Override public @Unmodifiable List<DisplayInfo> displays() { return displays; }
        @Override public void setListener(@Nullable Runnable onTopologyChanged) { listener = onTopologyChanged; }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == DisplayTopologyCapability.class ? type.cast(this) : null;
        }
        @Override public void close() {}
    }
}
