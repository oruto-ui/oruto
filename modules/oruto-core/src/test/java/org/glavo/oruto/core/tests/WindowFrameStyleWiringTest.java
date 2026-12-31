package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowCornerPreference;
import org.glavo.oruto.spi.surface.WindowFrameStyleCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies `WindowHostSession` forwarding and fallback for `WindowFrameStyleCapability`.
@NotNullByDefault
final class WindowFrameStyleWiringTest {
    /// Minimal host and surface advertising `WindowFrameStyleCapability`.
    @NotNullByDefault
    private static final class StyledHost implements PlatformHost, WindowSurface, HostEventLoop, WindowFrameStyleCapability {
        /// Last requested corner preference.
        private @Nullable WindowCornerPreference cornerPreference;
        /// Last requested border color, tracked separately from absence of calls.
        private @Nullable Color borderColor;
        /// Counts border color calls including `null` resets.
        private int borderCalls;
        /// Current lifecycle state.
        private SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;

        /// Stores the requested corner policy.
        @Override public boolean setCornerPreference(WindowCornerPreference preference) {
            cornerPreference = preference;
            return true;
        }

        /// Stores the requested border color.
        @Override public boolean setBorderColor(@Nullable Color color) {
            borderCalls++;
            borderColor = color;
            return true;
        }

        /// Advertises only `WindowFrameStyleCapability`.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == WindowFrameStyleCapability.class ? type.cast(this) : null;
        }

        /// Returns a fixed name.
        @Override public String name() { return "styled-test"; }
        /// Returns this host as its event loop.
        @Override public HostEventLoop eventLoop() { return this; }
        /// Returns this surface.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return this; }
        /// Returns zero monotonic time.
        @Override public long nanoTime() { return 0L; }
        /// Runs the loop immediately without blocking.
        @Override public void runLoop() {}
        /// No-op wakeup.
        @Override public void wakeUp() {}
        /// No-op exit request.
        @Override public void requestExit() {}
        /// No-op posted task.
        @Override public void post(Runnable task) { task.run(); }
        /// Reports loop thread ownership.
        @Override public boolean isPlatformThread() { return true; }
        /// Accepts title updates.
        @Override public void setTitle(String title) {}
        /// Accepts visibility updates.
        @Override public void setVisible(boolean visible) {}
        /// No-op wakeup request.
        @Override public void requestWakeup() {}
        /// Fixed surface metrics.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(320, 200), new IntSize(320, 200), 1f, Rect.EMPTY);
        }
        /// Fixed surface identity.
        @Override public long surfaceId() { return 1L; }
        /// Fixed surface generation.
        @Override public long surfaceGeneration() { return 1L; }
        /// Tracks lifecycle state.
        @Override public SurfaceLifecycleState lifecycleState() { return state; }
        /// Rejects popups in this unit test.
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
            throw new UnsupportedOperationException();
        }
        /// Accepts event listener registration.
        @Override public void setEventListener(SurfaceEventListener listener) {}
        /// Accepts frame pacing updates.
        @Override public void setFramePacing(FramePacingConfig config) {}
        /// Marks the surface destroyed.
        @Override public void close() { state = SurfaceLifecycleState.CLOSED; }
    }

    /// Forwards corner preference and border color (including `null` resets) when supported.
    @Test void forwardsFrameStyleCapability() {
        var host = new StyledHost();
        try (var session = new WindowHostSession(host, host, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            assertTrue(session.setWindowCornerPreference(WindowCornerPreference.ROUND_SMALL));
            assertEquals(WindowCornerPreference.ROUND_SMALL, host.cornerPreference);

            var red = Color.srgb(1f, 0f, 0f);
            assertTrue(session.setWindowBorderColor(red));
            assertEquals(1, host.borderCalls);
            assertEquals(red, host.borderColor);

            assertTrue(session.setWindowBorderColor(null));
            assertEquals(2, host.borderCalls);
            assertNull(host.borderColor);
        }
    }

    /// Returns `false` cleanly when the backing surface does not advertise frame styling.
    @Test void returnsFalseWhenUnsupported() {
        try (var host = new VirtualOutputHost();
             var surface = host.createWindow(new WindowDescriptor("Plain", new Size(320, 200), true, true));
             var session = new WindowHostSession(host, surface, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            assertFalse(session.setWindowCornerPreference(WindowCornerPreference.ROUND));
            assertFalse(session.setWindowBorderColor(Color.srgb(0f, 0f, 1f)));
        }
    }
}
