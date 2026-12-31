package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.SubpixelLayoutResolver;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.DisplayListSink;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.tree.ClipNode;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.scene.tree.TransformNode;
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

/// Verifies safe subpixel resolution, dynamic `FramePump` refresh pacing, and e-paper scene adaptations.
@NotNullByDefault
final class DisplayMediumAndSubpixelTest {
    /// Checks every safe subpixel resolution rule including OLED, high-DPI, rotation, and explicit override.
    @Test
    void subpixelLayoutResolutionMatrix() {
        assertEquals(SubpixelLayout.RGB_HORIZONTAL,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.RGB_HORIZONTAL, DisplayMedium.STANDARD, 1.0f, null));
        assertEquals(SubpixelLayout.BGR_HORIZONTAL,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.BGR_HORIZONTAL, DisplayMedium.STANDARD, 1.25f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.RGB_HORIZONTAL, DisplayMedium.STANDARD, 1.5f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.RGB_HORIZONTAL, DisplayMedium.OLED, 1.0f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.RGB_HORIZONTAL, DisplayMedium.E_PAPER, 1.0f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.NON_STANDARD, DisplayMedium.STANDARD, 1.0f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.RGB_VERTICAL, DisplayMedium.STANDARD, 1.0f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.BGR_VERTICAL, DisplayMedium.STANDARD, 1.0f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.UNKNOWN, DisplayMedium.STANDARD, 1.0f, null));
        assertEquals(SubpixelLayout.NONE,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.NONE, DisplayMedium.STANDARD, 1.0f, null));
        assertEquals(SubpixelLayout.BGR_HORIZONTAL,
                SubpixelLayoutResolver.resolve(DisplaySubpixelOrder.NON_STANDARD, DisplayMedium.OLED, 2.0f,
                        SubpixelLayout.BGR_HORIZONTAL));
    }

    /// Changing `surface.compositionIntervalNanos()` mid-animation immediately changes `FramePump` cadence.
    @Test
    void dynamicRefreshRatePacingInFramePump() throws Exception {
        var intervalNanos = new AtomicLong(60_000_000L);
        var host = new DynamicHost(intervalNanos, new DisplayCapabilities(
                60f, DisplaySubpixelOrder.UNKNOWN, DisplayColorSpace.SRGB, 1f, DisplayMedium.STANDARD, 203f));
        var frames = new AtomicInteger();
        var presenter = new SurfacePresenter() {
            @Override public boolean present(Surface surface, Scene scene, @Nullable org.glavo.oruto.scene.composition.EvaluatedPose pose, @Nullable org.glavo.oruto.base.geometry.DamageRegion damage, long id) {
                frames.incrementAndGet();
                return true;
            }
            @Override public boolean supportsIndependentPresentation(Surface surface) { return true; }
        };
        var box = BoxWidget.create().width(100f).height(100f).style(s -> s
                .background(Color.argb8(0xFF2563EB))
                .opacity(1f)
                .pseudo(org.glavo.oruto.core.style.PseudoState.HOVERED, h -> h.opacity(0.05f))
                .transition(org.glavo.oruto.core.style.StyleKey.OPACITY,
                        new TweenTransition(1_500_000_000L, Easing.LINEAR)));
        var root = BoxWidget.create().children(box);
        var ui = new UIRuntime();
        try (var session = new WindowHostSession(host, host, ui, presenter,
                new ResourceLifecycleTracker(), RenderThreadingMode.DEDICATED_RENDER_THREAD)) {
            session.mount(root);
            // Drive an active offloaded opacity transition on the composition thread.
            ui.runEventBatch(() -> box.setPseudoState(org.glavo.oruto.core.style.PseudoState.HOVERED, true));
            session.commit();
            assertFalse(java.util.Objects.requireNonNull(ui.lastScene()).compositionTracks().isEmpty());
            session.runOnPresentBarrier(() -> {});

            int startSlow = frames.get();
            Thread.sleep(200L);
            int slowTicks = frames.get() - startSlow;
            assertTrue(slowTicks >= 2 && slowTicks <= 5,
                    () -> "Expected slow pacing (~60ms/frame), saw " + slowTicks);

            // Switch live surface refresh interval to 4ms (250 Hz equivalent) mid-flight.
            intervalNanos.set(4_000_000L);
            Thread.sleep(70L); // Let the already-parked 60ms tick expire and sample the new 4ms interval.
            int startFast = frames.get();
            Thread.sleep(150L);
            int fastTicks = frames.get() - startFast;
            assertTrue(fastTicks > slowTicks * 2 && fastTicks >= 10,
                    () -> "Expected faster ticks after interval change (slow=" + slowTicks + ", fast=" + fastTicks + ")");
        }
    }

    /// `DisplayMedium.E_PAPER` forces reduced motion, grayscale text, and strips optical glass and shadows.
    @Test
    void ePaperDisablesGlassShadowsMotionAndSubpixelAa() {
        var standardCaps = new DisplayCapabilities(
                60f, DisplaySubpixelOrder.RGB_HORIZONTAL, DisplayColorSpace.SRGB, 1f, DisplayMedium.STANDARD, 203f);
        var ePaperCaps = new DisplayCapabilities(
                10f, DisplaySubpixelOrder.RGB_HORIZONTAL, DisplayColorSpace.SRGB, 1f, DisplayMedium.E_PAPER, 203f);
        var host = new DynamicHost(new AtomicLong(16_666_667L), standardCaps);
        var configured = new CopyOnWriteArrayList<SubpixelLayout>();
        var lastScene = new AtomicReference<@Nullable Scene>();
        var presenter = new SurfacePresenter() {
            @Override public void configureText(SubpixelLayout layout, GlyphHintingMode hinting) {
                configured.add(layout);
            }
            @Override public boolean present(Surface surface, Scene scene, @Nullable org.glavo.oruto.scene.composition.EvaluatedPose pose, @Nullable org.glavo.oruto.base.geometry.DamageRegion damage, long id) {
                lastScene.set(scene);
                return true;
            }
        };

        var card = BoxWidget.create()
                .width(120f)
                .height(80f)
                .opticalGlass(OpticalGlassSpec.frosted(12f, Color.argb8(0x40FFFFFF)))
                .style(s -> s.background(Color.WHITE)
                        .shadow(Shadow.outer(0f, 4f, 8f, Color.argb8(0x66000000))));
        var ui = new UIRuntime();
        try (var session = new WindowHostSession(host, host, ui, presenter,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(card);
            assertEquals(DisplayMedium.STANDARD, card.environment().get(Environment.DISPLAY_MEDIUM));
            assertEquals(SubpixelLayout.RGB_HORIZONTAL, card.environment().get(Environment.SUBPIXEL_LAYOUT));
            assertFalse(card.environment().get(Environment.REDUCED_MOTION));
            assertTrue(configured.contains(SubpixelLayout.RGB_HORIZONTAL));
            var standardStats = inspect(java.util.Objects.requireNonNull(lastScene.get()));
            assertTrue(standardStats.glass > 0, "Expected optical glass on STANDARD display");
            assertTrue(standardStats.shadows > 0, "Expected shadow on STANDARD display");

            // Flip active display to E_PAPER and verify immediate adaptation.
            host.updateCapabilities(ePaperCaps);
            session.commit();
            assertEquals(DisplayMedium.E_PAPER, card.environment().get(Environment.DISPLAY_MEDIUM));
            assertEquals(SubpixelLayout.NONE, card.environment().get(Environment.SUBPIXEL_LAYOUT));
            assertTrue(card.environment().get(Environment.REDUCED_MOTION));
            assertEquals(SubpixelLayout.NONE, configured.getLast());
            var ePaperStats = inspect(java.util.Objects.requireNonNull(lastScene.get()));
            assertEquals(0, ePaperStats.glass, "Optical glass must be stripped on E_PAPER");
            assertEquals(0, ePaperStats.shadows, "Shadows must be stripped on E_PAPER");
        }
    }

    /// Counts optical glass and shadow commands inside a projected scene.
    private static DrawCounts inspect(Scene scene) {
        var counts = new DrawCounts();
        walk(scene.root(), counts);
        return counts;
    }

    /// Walks all scene nodes collecting display-list command counts.
    private static void walk(SceneNode node, DrawCounts counts) {
        switch (node) {
            case DisplayListNode dl -> dl.displayList().replay(new DisplayListSink() {
                @Override public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {}
                @Override public void popTransform() {}
                @Override public void pushRectClip(float x, float y, float width, float height) {}
                @Override public void pushRoundedRectClip(float x, float y, float width, float height,
                                                          float tl, float tr, float br, float bl) {}
                @Override public void pushPathClip(org.glavo.oruto.scene.Path path, org.glavo.oruto.scene.FillRule rule) {}
                @Override public void popClip() {}
                @Override public void pushLayer(float opacity, org.glavo.oruto.scene.BlendMode blendMode,
                                                boolean hasBounds, float bx, float by, float bw, float bh,
                                                float backdropBlurRadius) {}
                @Override public void popLayer() {}
                @Override public void fillRect(float x, float y, float width, float height, org.glavo.oruto.scene.Brush brush) {}
                @Override public void fillRoundedRect(float x, float y, float width, float height,
                                                      float tl, float tr, float br, float bl,
                                                      org.glavo.oruto.scene.Brush brush) {}
                @Override public void strokeRoundedRect(float x, float y, float width, float height,
                                                        float tl, float tr, float br, float bl,
                                                        float strokeWidth, org.glavo.oruto.scene.Brush brush) {}
                @Override public void drawOpticalGlass(RoundedRect rect, OpticalGlassSpec spec) { counts.glass++; }
                @Override public void drawShadow(float x, float y, float w, float h,
                                                 float tl, float tr, float br, float bl,
                                                 float ox, float oy, float blur, float spread,
                                                 Color color, boolean inset) { counts.shadows++; }
                @Override public void fillPath(org.glavo.oruto.scene.Path path, org.glavo.oruto.scene.FillRule fillRule,
                                               org.glavo.oruto.scene.Brush brush) {}
                @Override public void strokePath(org.glavo.oruto.scene.Path path, org.glavo.oruto.scene.Stroke stroke,
                                                 org.glavo.oruto.scene.Brush brush) {}
                @Override public void drawImage(org.glavo.oruto.base.resource.ImageResourceId imageId,
                                                float dstX, float dstY, float dstW, float dstH,
                                                boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                                                org.glavo.oruto.scene.ImageSampling sampling, float opacity) {}
                @Override public void drawGlyphRun(org.glavo.oruto.base.resource.GlyphRun run, float x, float y,
                                                   org.glavo.oruto.scene.Brush brush) {}
                @Override public void drawDisplayList(org.glavo.oruto.scene.DisplayList child) { child.replay(this); }
            });
            case GroupNode g -> { for (var child : g.children()) walk(child, counts); }
            case ClipNode c -> walk(c.child(), counts);
            case ScrollNode s -> walk(s.child(), counts);
            case LayerNode l -> walk(l.child(), counts);
            case TransformNode t -> walk(t.child(), counts);
            default -> {}
        }
    }

    /// Mutable command counters used by [inspect].
    @NotNullByDefault
    private static final class DrawCounts {
        /// Recorded optical glass commands.
        int glass;
        /// Recorded shadow commands.
        int shadows;
    }

    /// Minimal synchronous host exposing mutable refresh interval and display capabilities.
    @NotNullByDefault
    private static final class DynamicHost implements PlatformHost, WindowSurface, HostEventLoop, DisplayTopologyCapability {
        /// Owner thread running inline tests.
        private final Thread owner = Thread.currentThread();
        /// Live composition interval supplier.
        private final AtomicLong intervalNanos;
        /// Current display snapshot.
        private @Unmodifiable List<DisplayInfo> displays;
        /// Registered topology listener.
        private @Nullable Runnable topologyListener;

        /// Initializes a 1.0x single-display host with the given interval and capabilities.
        DynamicHost(AtomicLong intervalNanos, DisplayCapabilities capabilities) {
            this.intervalNanos = intervalNanos;
            this.displays = List.of(display(capabilities));
        }

        /// Replaces the active display's capabilities and notifies observers synchronously.
        void updateCapabilities(DisplayCapabilities next) {
            displays = List.of(display(next));
            if (topologyListener != null) topologyListener.run();
        }

        /// Builds a 320x240 logical primary display.
        private static DisplayInfo display(DisplayCapabilities capabilities) {
            var bounds = new Rect(0, 0, 320, 240);
            return new DisplayInfo(1L, "Test", true, bounds, bounds, new IntRect(0, 0, 320, 240), 1f, capabilities);
        }

        @Override public String name() { return "dynamic-test"; }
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
        @Override public long compositionIntervalNanos() { return intervalNanos.get(); }
        @Override public boolean supportsIndependentPresentation() { return true; }
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void requestWakeup() {}
        @Override public void setTitle(String title) {}
        @Override public void setVisible(boolean visible) {}
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
            throw new UnsupportedOperationException();
        }
        @Override public @Unmodifiable List<DisplayInfo> displays() { return displays; }
        @Override public void setListener(@Nullable Runnable onTopologyChanged) { topologyListener = onTopologyChanged; }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == DisplayTopologyCapability.class ? type.cast(this) : null;
        }
        @Override public void close() {}
    }
}
