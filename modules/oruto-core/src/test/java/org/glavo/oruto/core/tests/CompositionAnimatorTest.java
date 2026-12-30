package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.CompositionAnimator;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.CompositionSubLayer;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Samples real composition presentations on a virtual clock independent of UI commits.
@NotNullByDefault
final class CompositionAnimatorTest {
    /// Nonzero origin distinguishes mount time from a zero-based descriptor.
    private static final long START = 5_000_000_000L;
    /// Linear timing for authored channels.
    private static final CompositionCurve LINEAR = new CompositionCurve.Linear();

    /// A retained CPU surface showing one dark rectangle against a white background.
    @NotNullByDefault
    private static final class Rig implements AutoCloseable {
        /// Raw monotonic time, including instants between render samples.
        final AtomicLong time = new AtomicLong(START);
        /// Single-thread event queue with externally driven time.
        final VirtualOutputHost host = new VirtualOutputHost(time::get, 1);
        /// Retained pixels and wakeup counters.
        final VirtualOutputSurface surface = host.createWindow(
                new WindowDescriptor("Motion", new Size(160, 48), false, false));
        /// Source of logical commits.
        final UIRuntime ui = new UIRuntime();
        /// Inline frame pump driven only by queued wakeups.
        final WindowHostSession session = new WindowHostSession(host, surface, ui,
                SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);
        /// Target whose mount can be recycled.
        final BoxWidget box = BoxWidget.create().size(20, 20).style(s -> s.bg(Color.BLACK));
        /// Parent keeps the target at its preferred size.
        final RowWidget root = RowWidget.create();

        /// Prepares the widget for optional pre-mount configuration.
        Rig() { root.children(box); }

        /// Published descriptors for the current mount.
        CompositionTrackTable tracks() { return Objects.requireNonNull(ui.lastScene()).compositionTracks(); }

        /// Returns the transform independently of slot allocation order.
        MotionTransformTrack transform() {
            for (var track : tracks().tracks()) {
                if (track instanceof MotionTransformTrack transform) return transform;
            }
            throw new AssertionError("Missing motion transform");
        }

        /// Reads a grayscale sample through the center of the box.
        int pixel(int x) {
            return Byte.toUnsignedInt(surface.lastPresentedPixels().get(ValueLayout.JAVA_BYTE, (10 * 160L + x) * 4));
        }

        /// Finds the moving leading edge, including fractional raster positions.
        int leadingEdge() {
            for (int x = 0; x < 160; x++) if (pixel(x) < 128) return x;
            throw new AssertionError("Missing dark rectangle");
        }

        /// Commits one visual replacement without scheduling a layout or a UI ticker.
        void commitPaint() {
            long before = ui.commitVersion();
            var snapshot = Objects.requireNonNull(session.commit());
            assertEquals(DirtyDomain.PAINT.mask(), snapshot.dirtyMaskProcessed());
            assertEquals(before + 1, ui.commitVersion());
            assertEquals(0, ui.activeTickers());
            assertFalse(ui.hasPendingWork());
        }

        /// Even a previously queued paint must stop requesting new work after retirement.
        void assertParked() {
            long count = session.presentationCount();
            long version = ui.commitVersion();
            surface.resetWakeupCount();
            time.addAndGet(1_000_000_000);
            host.drainPending();
            assertEquals(0, host.drainPending());
            assertEquals(0, surface.wakeupCount());
            assertEquals(count, session.presentationCount());
            assertEquals(version, ui.commitVersion());
            assertNull(ui.lastFailure());
        }

        /// Retires the frame pump before its host.
        @Override public void close() {
            try (host) { session.close(); }
        }
    }

    /// Retargeting the aperture preserves each edge's velocity and reuses its identity.
    @Test void interruptClip() {
        try (var rig = new Rig()) {
            var controller = CompositionAnimator.attach(rig.box);
            controller.clipTo(new Rect(0, 0, 4, 20), 4, Duration.ofSeconds(1), LINEAR);
            rig.session.mount(rig.root);
            var first = assertInstanceOf(MotionClipTrack.class, rig.tracks().tracks().getFirst());
            assertEquals(20, first.right().sample(START));
            long now = rig.time.addAndGet(500_000_000);
            rig.host.drainPending();
            assertEquals(12, first.right().sample(now));
            assertEquals(0, rig.pixel(10));
            assertEquals(255, rig.pixel(14));
            controller.clipTo(new Rect(0, 0, 18, 20), 1, CompositionSpring.SNAPPY);
            rig.commitPaint();
            var second = assertInstanceOf(MotionClipTrack.class, rig.tracks().tracks().getFirst());
            assertEquals(first.slotId(), second.slotId());
            assertEquals(first.right().sample(now), second.right().sample(now));
            assertEquals(first.right().velocityAt(now), second.right().velocityAt(now), .001);
            assertEquals(first.cornerRadius().velocityAt(now), second.cornerRadius().velocityAt(now), .001);
            controller.snapToTargets();
            rig.commitPaint();
            assertTrue(rig.tracks().tracks().isEmpty());
            assertEquals(0, rig.pixel(16));
            assertEquals(255, rig.pixel(19));
            controller.reset();
            rig.commitPaint();
            assertEquals(0, rig.pixel(19));
            rig.assertParked();
        }
    }

    /// A skin whose chrome and moving foreground are independently recorded.
    @NotNullByDefault
    private static final class MovingSkin implements ControlSkin<Button> {
        /// Motion remains independent of the widget's own decorators.
        private final CompositionBinding binding = new CompositionBinding(
                MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                        new ScalarMotion.Tween(0, 80, START, 1_000_000_000, LINEAR, CompositionRepeat.ONCE),
                        new ScalarMotion.Constant(0)), null);
        /// Number of recordings for the base and moving drawings.
        private int chrome, indicator;

        /// Uses the available surface.
        @Override public LayoutMetrics measure(Button button, LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(160, 48);
        }

        /// Paints stationary edge strips.
        @Override public void paint(Button button, Canvas canvas, Rect bounds, float scale) {
            chrome++;
            canvas.fillRect(bounds, Brush.solid(Color.WHITE));
            canvas.fillRect(new Rect(0, 0, 2, 48), Brush.solid(Color.BLACK));
            canvas.fillRect(new Rect(158, 0, 2, 48), Brush.solid(Color.BLACK));
        }

        /// The foreground is recorded in control-local coordinates.
        @Override public @Unmodifiable List<CompositionSubLayer> compositionSubLayers(
                Button button, Rect bounds, float scale, long nowNanos) {
            return List.of(new CompositionSubLayer(1, canvas -> {
                indicator++;
                canvas.fillRect(new Rect(5, 5, 10, 10), Brush.solid(Color.BLACK));
            }, binding));
        }
    }

    /// A render-only frame moves the foreground without touching either painter.
    @Test void localComposition() {
        try (var rig = new Rig()) {
            var skin = new MovingSkin();
            rig.session.mount(Button.of("").skin(skin));
            long version = rig.ui.commitVersion();
            assertEquals(0, rig.pixel(10));
            assertEquals(255, rig.pixel(50));
            rig.time.addAndGet(500_000_000);
            rig.host.drainPending();
            assertEquals(0, rig.pixel(1));
            assertEquals(255, rig.pixel(10));
            assertEquals(0, rig.pixel(50));
            assertEquals(0, rig.pixel(159));
            assertEquals(1, skin.chrome);
            assertEquals(1, skin.indicator);
            assertEquals(version, rig.ui.commitVersion());
            assertEquals(0, rig.ui.activeTickers());
        }
    }

    /// A spring configured before mount moves through distinct pixels with a single logical commit.
    @Test void settlesAndParks() {
        try (var rig = new Rig()) {
            CompositionAnimator.attach(rig.box).translateTo(80, 0, CompositionSpring.SNAPPY);
            rig.session.mount(rig.root);
            assertEquals(1, rig.ui.commitVersion());
            assertEquals(0, rig.ui.activeTickers());
            var spring = assertInstanceOf(ScalarMotion.Spring.class, rig.transform().translateX());
            assertEquals(START, spring.startTimeNanos());
            int previous = rig.leadingEdge();
            assertEquals(0, previous);
            for (long elapsed : new long[]{40_000_000, 75_000_000, 120_000_000, 180_000_000,
                    spring.settlingDurationNanos()}) {
                rig.time.set(START + elapsed);
                rig.host.drainPending();
                int next = rig.leadingEdge();
                assertTrue(next > previous);
                assertEquals(spring.sample(rig.time.get()), next, 1f);
                assertEquals(1, rig.ui.commitVersion());
                previous = next;
            }
            assertEquals(80, previous);
            assertEquals(6, rig.session.presentationCount());
            assertFalse(rig.tracks().hasActiveTracks(rig.time.get()));
            rig.assertParked();
        }
    }

    /// A reversal between presentations samples the actual interruption instant and preserves other channels.
    @Test void interruptBetweenFrames() {
        try (var rig = new Rig()) {
            rig.session.mount(rig.root);
            var animator = CompositionAnimator.attach(rig.box);
            animator.translateTo(80, 0, CompositionSpring.BOUNCY)
                    .scaleTo(1.2f, 1.5f, Duration.ofSeconds(1), LINEAR)
                    .rotateTo(.25f, CompositionSpring.SMOOTH)
                    .opacityTo(.8f, Duration.ofSeconds(1), LINEAR);
            rig.commitPaint();
            assertEquals(2, rig.tracks().size());
            var original = rig.transform();
            var tracks = rig.tracks().tracks();
            var opacity = assertInstanceOf(MotionOpacityTrack.class,
                    tracks.getFirst() == original ? tracks.getLast() : tracks.getFirst());
            rig.time.set(START + 20_000_000);
            rig.host.drainPending();
            long now = START + 50_000_000;
            rig.time.set(now);
            animator.translateTo(0, 0, CompositionSpring.SNAPPY);
            rig.commitPaint();
            var redirected = rig.transform();
            assertEquals(original.slotId(), redirected.slotId());
            assertEquals(original.scaleX(), redirected.scaleX());
            assertEquals(original.scaleY(), redirected.scaleY());
            assertEquals(original.rotationRadians(), redirected.rotationRadians());
            assertEquals(opacity, rig.tracks().find(opacity.slotId()));
            var motion = redirected.translateX();
            assertEquals(original.translateX().sample(now), motion.sample(now));
            assertEquals(original.translateX().velocityAt(now), motion.velocityAt(now));
            assertTrue(motion.sample(now) > 0);
            assertTrue(motion.sample(now + 1_000_000) > motion.sample(now));
            assertTrue(motion.sample(now + 200_000_000) < motion.sample(now));
            assertEquals(0f, motion.sample(now + 1_000_000_000));
        }
    }

    /// Pivot coordinates follow both the layout origin and the latest size without restarting playback.
    @Test void pivotFollowsBounds() {
        try (var rig = new Rig()) {
            rig.root.gap(0).children(BoxWidget.create().size(16, 10), rig.box);
            rig.session.mount(rig.root);
            var animator = CompositionAnimator.attach(rig.box).scaleTo(2, 3, CompositionSpring.SMOOTH);
            rig.commitPaint();
            var initial = rig.transform();
            assertEquals(26, initial.pivotX());
            assertEquals(10, initial.pivotY());
            rig.time.addAndGet(50_000_000);
            rig.box.size(40, 32);
            rig.session.commit();
            assertEquals(36, rig.transform().pivotX());
            assertEquals(16, rig.transform().pivotY());
            animator.pivot(.25f, .75f);
            rig.commitPaint();
            assertEquals(26, rig.transform().pivotX());
            assertEquals(24, rig.transform().pivotY());
            assertEquals(initial.slotId(), rig.transform().slotId());
            assertEquals(initial.scaleX(), rig.transform().scaleX());
        }
    }

    /// Reduced motion freezes a loop at its origin and resolves a finite spring to its exact target.
    @Test void reducedMotion() {
        try (var rig = new Rig()) {
            var loop = new ScalarMotion.Keyframes(List.of(new ScalarMotion.Keyframe(0, .5f, LINEAR),
                    new ScalarMotion.Keyframe(1, 0, LINEAR)), START, 500_000_000, CompositionRepeat.LOOP);
            CompositionAnimator.attach(rig.box).animateOpacity(loop).translateTo(80, 0, CompositionSpring.BOUNCY);
            rig.session.mount(rig.root, Environment.empty().with(Environment.REDUCED_MOTION, true));
            assertTrue(rig.tracks().isEmpty());
            assertEquals(255, rig.pixel(10));
            assertTrue(rig.pixel(90) > 0 && rig.pixel(90) < 255);
            rig.assertParked();
        }
    }

    /// Snapping freezes target values, whereas resetting restores the unmodified geometry.
    @Test void snapAndReset() {
        try (var rig = new Rig()) {
            rig.session.mount(rig.root);
            var animator = CompositionAnimator.attach(rig.box)
                    .translateTo(60, 0, Duration.ofSeconds(1), LINEAR)
                    .opacityTo(.75f, CompositionSpring.SMOOTH);
            rig.commitPaint();
            rig.time.addAndGet(100_000_000);
            rig.host.drainPending();
            animator.snapToTargets();
            rig.commitPaint();
            assertFalse(rig.tracks().hasActiveTracks(rig.time.get()));
            assertEquals(255, rig.pixel(10));
            assertTrue(rig.pixel(70) > 0 && rig.pixel(70) < 255);
            rig.assertParked();
            animator.reset();
            rig.commitPaint();
            assertTrue(rig.tracks().isEmpty());
            assertEquals(0, rig.pixel(10));
            assertEquals(255, rig.pixel(70));
            rig.assertParked();
        }
    }

    /// Removing a widget retires its active slots and remounting cannot revive an old transition.
    @Test void recycleMount() {
        try (var rig = new Rig()) {
            rig.session.mount(rig.root);
            CompositionAnimator.attach(rig.box).translateTo(80, 0, CompositionSpring.BOUNCY);
            rig.commitPaint();
            long oldSlot = rig.transform().slotId();
            rig.time.addAndGet(70_000_000);
            rig.host.drainPending();
            assertTrue(rig.leadingEdge() > 0);
            rig.root.children(BoxWidget.create());
            rig.session.commit();
            assertFalse(rig.box.isMounted());
            assertTrue(rig.tracks().isEmpty());
            rig.assertParked();
            rig.root.children(rig.box);
            rig.session.commit();
            assertTrue(rig.tracks().isEmpty());
            assertEquals(0, rig.leadingEdge());
            CompositionAnimator.attach(rig.box).translateTo(40, 0, CompositionSpring.SMOOTH);
            rig.commitPaint();
            assertNotEquals(oldSlot, rig.transform().slotId());
            assertEquals(0, rig.leadingEdge());
        }
    }

    /// The animator overrides a direct binding only on channels that it owns.
    @Test void directBinding() {
        try (var rig = new Rig()) {
            var track = new MotionOpacityTrack(CompositionSlot.allocate().id(),
                    new ScalarMotion.Tween(1, .2f, START, 500_000_000, LINEAR, CompositionRepeat.ONCE));
            assertThrows(IllegalArgumentException.class, () -> rig.box.animateTransform(track));
            rig.box.animateOpacity(track);
            rig.session.mount(rig.root);
            var animator = CompositionAnimator.attach(rig.box).translateTo(10, 0, CompositionSpring.SMOOTH);
            rig.commitPaint();
            assertEquals(track, rig.tracks().find(track.slotId()));
            animator.opacityTo(.7f, CompositionSpring.SNAPPY);
            rig.commitPaint();
            assertNull(rig.tracks().find(track.slotId()));
            animator.reset();
            rig.commitPaint();
            assertEquals(List.of(track), rig.tracks().tracks());
        }
    }
}
