package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.VirtualOutputSurface;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionTrackTable;
import org.glavo.oruto.scene.composition.MotionOpacityTrack;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Independent style channels use host time and leave the UI idle between state changes.
@NotNullByDefault
final class StyleTransitionOffloadingTest {
    /// Nonzero host origin distinct from the scaled UI clock.
    private static final long START = 5_000_000_000L;

    /// Offscreen hover target and deterministic frame pump.
    @NotNullByDefault
    private static final class Rig implements AutoCloseable {
        /// Monotonic time controlled independently of presentations.
        final AtomicLong time = new AtomicLong(START);
        /// Owner-thread event queue.
        final VirtualOutputHost host = new VirtualOutputHost(time::get, 1);
        /// Grayscale pixel samples and wakeup counts.
        final VirtualOutputSurface surface = host.createWindow(
                new WindowDescriptor("Style transitions", new Size(48, 48), false, false));
        /// Logical publication source.
        final UIRuntime ui = new UIRuntime();
        /// Renders into the retained CPU surface.
        final WindowHostSession session = new WindowHostSession(host, surface, ui,
                SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);
        /// The styled box occupies the upper left corner.
        final BoxWidget box = BoxWidget.create().size(24, 24);

        /// Configures separate spring and tween channels under one pseudo-state.
        Rig(boolean reduced) {
            var spring = new SpringTransition(SpringSpec.SNAPPY);
            var tween = new TweenTransition(200_000_000L, Easing.EASE_OUT);
            box.style(s -> s.bg(Color.BLACK)
                    .pseudo(PseudoState.HOVERED, h -> h.opacity(.25f).translateY(6f).scale(.8f))
                    .transition(StyleKey.OPACITY, tween)
                    .transition(StyleKey.TRANSLATE_Y, spring)
                    .transition(StyleKey.SCALE_X, tween)
                    .transition(StyleKey.SCALE_Y, tween));
            ui.setFrameClock(t -> t / 2);
            session.mount(RowWidget.create().children(box), Environment.empty().with(Environment.REDUCED_MOTION, reduced));
            assertTrue(tracks().isEmpty());
        }

        /// Commits one hover change, leaving further sampling entirely to the presenter.
        void hover(boolean hovered) {
            ui.runEventBatch(() -> box.setPseudoState(PseudoState.HOVERED, hovered));
            assertNotNull(session.commit());
            assertFalse(ui.hasPendingWork());
            assertEquals(0, ui.activeTickers());
        }

        /// Channels published at the latest UI commit.
        CompositionTrackTable tracks() {
            return Objects.requireNonNull(ui.lastScene()).compositionTracks();
        }

        /// Returns the transform regardless of slot allocation order.
        MotionTransformTrack transform() {
            return assertInstanceOf(MotionTransformTrack.class, tracks().find(box.styleTransformSlot()));
        }

        /// Reads one grayscale component inside the box throughout its motion.
        int pixel() {
            return Byte.toUnsignedInt(surface.lastPresentedPixels().get(ValueLayout.JAVA_BYTE, (12 * 48L + 12) * 4));
        }

        /// Disposes the presenter before its host.
        @Override public void close() {
            try (host) { session.close(); }
        }
    }

    /// Multiple intermediate frames and the exact endpoint require no extra logical publications.
    @Test void hoverSettlesAndParks() {
        try (var rig = new Rig(false)) {
            rig.hover(true);
            assertEquals(2, rig.tracks().size());
            var opacity = assertInstanceOf(MotionOpacityTrack.class, rig.tracks().find(org.glavo.oruto.core.internal.CoreInternalAccess.styleOpacitySlot(rig.box)));
            var tween = assertInstanceOf(ScalarMotion.Tween.class, opacity.opacity());
            assertEquals(CompositionCurve.CubicBezier.EASE_OUT, tween.curve());
            assertEquals(START, tween.startTimeNanos());
            var transform = rig.transform();
            assertEquals(transform.scaleX(), transform.scaleY());
            assertTrue(transform.scaleX().isActiveAt(START));
            var spring = assertInstanceOf(ScalarMotion.Spring.class, transform.translateY());
            assertEquals(START, spring.startTimeNanos());
            long version = rig.ui.commitVersion();
            long count = rig.session.presentationCount();
            int pixel = rig.pixel();
            for (long elapsed : new long[]{50_000_000L, 100_000_000L, spring.settlingDurationNanos()}) {
                rig.time.set(START + elapsed);
                rig.host.drainPending();
                int next = rig.pixel();
                assertTrue(next > pixel);
                pixel = next;
                assertEquals(version, rig.ui.commitVersion());
                assertFalse(rig.ui.hasPendingWork());
            }
            assertEquals(count + 3, rig.session.presentationCount());
            assertFalse(rig.tracks().hasActiveTracks(rig.time.get()));
            rig.surface.resetWakeupCount();
            rig.time.addAndGet(1_000_000_000L);
            assertEquals(0, rig.host.drainPending());
            assertEquals(0, rig.surface.wakeupCount());
            assertNull(rig.ui.lastFailure());
        }
    }

    /// Reversing between presentations preserves position and velocity in both channels.
    @Test void reverseHover() {
        try (var rig = new Rig(false)) {
            rig.hover(true);
            var original = rig.transform();
            long now = rig.time.addAndGet(50_000_000L);
            rig.hover(false);
            var reversed = rig.transform();
            assertEquals(original.slotId(), reversed.slotId());
            assertContinuous(original.translateY(), reversed.translateY(), now);
            assertContinuous(original.scaleX(), reversed.scaleX(), now);
            assertEquals(0f, reversed.translateY().sample(now + 1_000_000_000L));
            assertEquals(1f, reversed.scaleX().sample(now + 1_000_000_000L));
        }
    }

    /// Compares adjacent channels at the exact instant of interruption.
    private static void assertContinuous(ScalarMotion before, ScalarMotion after, long now) {
        assertNotEquals(0f, before.velocityAt(now));
        assertEquals(before.sample(now), after.sample(now));
        assertEquals(before.velocityAt(now), after.velocityAt(now), .001f);
    }

    /// Reduced motion keeps all decorators static and resolves their final values immediately.
    @Test void reducedMotion() {
        try (var rig = new Rig(true)) {
            rig.hover(true);
            assertTrue(rig.tracks().isEmpty());
            assertEquals(.25f, rig.box.presented(StyleKey.OPACITY));
            assertEquals(.8f, rig.box.presented(StyleKey.SCALE_X));
            assertEquals(6f, rig.box.presented(StyleKey.TRANSLATE_Y));
            assertEquals(Color.linearToSRGB8(.75f), rig.pixel(), 1);
        }
    }

    /// A raw linear easing runs independently until a custom binding takes over at the current sample.
    @Test void handBackToUI() {
        var key = StyleKey.TRANSLATE_X;
        var sheet = new StyleBuilder().pseudo(PseudoState.HOVERED, h -> h.translateX(20))
                .transition(key, new TweenTransition(100, Easing.LINEAR)).build();
        var env = Environment.empty();
        int hover = PseudoState.HOVERED.mask();
        try (var scope = new EffectScope(); var resolver = new StyleResolver(sheet, scope, () -> {})) {
            resolver.resolve(env, 0, 0, null);
            assertEquals(DirtyDomain.PAINT.mask(), resolver.resolve(env, hover, 10, null));
            assertNotNull(resolver.offloadedMotion(key));
            assertFalse(resolver.isAnimating());
            assertEquals(0, resolver.resolve(env, hover, 60, null));
            assertEquals(10f, resolver.presented(key));
            resolver.replace(new StyleBuilder().translateX(30)
                    .transition(key, new TweenTransition(100, t -> t * t)).build());
            resolver.resolve(env, hover, 60, null);
            assertNull(resolver.offloadedMotion(key));
            assertTrue(resolver.isAnimating());
            assertEquals(10f, resolver.presented(key));
            resolver.resolve(env, hover, 110, null);
            assertEquals(15f, resolver.presented(key));
            resolver.resolve(env, hover, 160, null);
            assertFalse(resolver.isAnimating());
            assertEquals(30f, resolver.presented(key));
        }
    }

    /// A settled channel retires on resolution. Undamped springs remain on the UI clock.
    @Test void retireAndFallback() {
        var key = StyleKey.ROTATION;
        var sheet = new StyleBuilder().pseudo(PseudoState.HOVERED, h -> h.rotation(() -> .5f))
                .transition(key, new TweenTransition(100, Easing.cubicBezier(.3f, 0, .7f, 1))).build();
        var env = Environment.empty();
        int hover = PseudoState.HOVERED.mask();
        try (var scope = new EffectScope(); var resolver = new StyleResolver(sheet, scope, () -> {})) {
            resolver.resolve(env, 0, 0, null);
            resolver.resolve(env, hover, 1, null);
            assertNotNull(resolver.offloadedMotion(key));
            resolver.resolve(env, hover, 101, null);
            assertNull(resolver.offloadedMotion(key));
            assertEquals(.5f, resolver.presented(key));
            resolver.replace(new StyleBuilder().rotation(0)
                    .transition(key, new SpringTransition(new SpringSpec(100, 0, 1, .001f))).build());
            resolver.resolve(env, 0, 102, null);
            assertTrue(resolver.isAnimating());
            assertNull(resolver.offloadedMotion(key));
            resolver.resolve(env.with(Environment.REDUCED_MOTION, true), 0, 103, null);
            assertEquals(0f, resolver.presented(key));
            assertFalse(resolver.isAnimating());
        }
    }
}
