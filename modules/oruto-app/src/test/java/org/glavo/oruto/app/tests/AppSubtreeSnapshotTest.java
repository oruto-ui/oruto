package org.glavo.oruto.app.tests;

import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.SubtreeSnapshotOptions;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end headless verification of {@code AppContext.snapshotWidget*}.
@NotNullByDefault
final class AppSubtreeSnapshotTest {
    /// Verifies transparent premultiplied snapshot, PNG encoding, and asset registration/release.
    @Test void snapshotWidgetPNGAndImageRegistration() throws Exception {
        var holder = new BoxWidget[1];
        var config = AppLaunchConfig.of("SnapshotTest", new Size(200, 120));
        try (var host = new StubHost();
             var session = OrutoApp.attach(host, config, app -> {
                 var card = BoxWidget.create().size(64, 48)
                         .style(s -> s.set(StyleKey.BACKGROUND, Brush.solid(Color.srgb(0.9f, 0.2f, 0.1f)))
                                 .set(StyleKey.CORNER_RADII, CornerRadii.all(14f)));
                 holder[0] = card;
                 return FlexWidget.create(FlexDirection.BLOCK).children(card);
             })) {
            var ctx = session.context();
            var card = holder[0];
            session.primaryWindow().session().commit();

            var opts = SubtreeSnapshotOptions.defaults().withBackgroundColor(Color.TRANSPARENT);
            try (var buffer = ctx.snapshotWidget(card, opts)) {
                assertEquals(64, buffer.width());
                assertEquals(48, buffer.height());
                assertEquals(AlphaMode.PREMULTIPLIED, buffer.alphaMode());
                // Corner outside rounded radius stays transparent; center stays opaque.
                assertEquals(0, buffer.segment().get(JAVA_BYTE, 3L) & 0xFF);
                long centerOffset = (24L * buffer.strideBytes()) + (32L * 4L) + 3L;
                assertEquals(255, buffer.segment().get(JAVA_BYTE, centerOffset) & 0xFF);
            }

            byte[] png = ctx.snapshotWidgetPNG(card, opts);
            assertTrue(png.length > 8);
            try (var decoded = ctx.assets().codecs().decode(java.lang.foreign.MemorySegment.ofArray(png))) {
                assertEquals(64, decoded.width());
                assertEquals(48, decoded.height());
            }

            var id = ctx.snapshotWidgetToImage(card, opts);
            assertNotNull(ctx.assets().resolveImage(id));
            ctx.assets().releaseImage(id);
            assertNull(ctx.assets().resolveImage(id));
        }
    }

    /// Minimal single-thread headless host.
    @NotNullByDefault
    private static final class StubHost implements PlatformHost {
        /// Inline event loop.
        private final HostEventLoop loop = new HostEventLoop() {
            @Override public boolean isPlatformThread() { return true; }
            @Override public void post(Runnable task) { task.run(); }
            @Override public void wakeUp() {}
            @Override public void requestExit() {}
            @Override public void runLoop() {}
        };

        @Override public String name() { return "stub-snapshot"; }
        @Override public HostEventLoop eventLoop() { return loop; }
        @Override public long nanoTime() { return System.nanoTime(); }
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
            return new StubWindow();
        }
        @Override public <C> @Nullable C queryCapability(Class<C> type) { return null; }
        @Override public void close() {}
    }

    /// Minimal headless window surface.
    @NotNullByDefault
    private static final class StubWindow implements WindowSurface {
        /// Current lifecycle state.
        private SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;

        @Override public long surfaceId() { return 1L; }
        @Override public long surfaceGeneration() { return 1L; }
        @Override public SurfaceLifecycleState lifecycleState() { return state; }
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(200, 120), new IntSize(200, 120), 1f, Rect.EMPTY);
        }
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void requestWakeup() {}
        @Override public void setTitle(String title) {}
        @Override public void setVisible(boolean visible) {}
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size size) {
            throw new UnsupportedOperationException();
        }
        @Override public <C> @Nullable C queryCapability(Class<C> type) { return null; }
        @Override public void close() { state = SurfaceLifecycleState.CLOSED; }
    }
}
