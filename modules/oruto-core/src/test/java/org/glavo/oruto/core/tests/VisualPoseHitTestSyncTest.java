package org.glavo.oruto.core.tests;

import com.sun.management.ThreadMXBean;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Input must observe the last successful presentation, including independent composition frames.
@NotNullByDefault
final class VisualPoseHitTestSyncTest {
    /// Room for the full translation and its original position.
    private static final Size SIZE = new Size(320, 180);
    /// One traversal in nanoseconds.
    private static final long DURATION = 1_000_000_000L;
    /// Allows exact midpoint assertions.
    private static final CompositionCurve LINEAR = new CompositionCurve.Linear();

    /// Creates a visual displacement without changing layout.
    private static MotionTransformTrack move(float x, float y) {
        return MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(0, x, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(0, y, 0, DURATION, LINEAR, CompositionRepeat.ONCE));
    }

    /// A fixed target whose press and captured release both depend on visual geometry.
    private static Button button(AtomicInteger clicks) {
        var button = Button.of("Go", clicks::incrementAndGet);
        button.fixedSize(100, 40);
        return button;
    }

    /// Delivers both phases through the platform entry point.
    private static void click(WindowHostSession session, float x, long time) {
        for (var action : List.of(HostPointerAction.DOWN, HostPointerAction.UP)) {
            session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action,
                    x, 20, 0, 0, 1, action == HostPointerAction.DOWN ? 1 : 0, 0, time));
        }
    }

    /// Waits for publication after the presenter has returned, without scheduling an extra UI commit.
    private static void awaitPresentation(WindowHostSession session, long count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (session.presentationCount() < count && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(100_000);
        }
        assertEquals(count, session.presentationCount());
    }

    /// Clearing the final application track restores the unanimated projection.
    @Test void clearTransform() {
        var button = button(new AtomicInteger());
        var bounds = new Rect(0, 0, 80, 40);
        button.animateTransform(move(20, 0));
        assertNotNull(org.glavo.oruto.core.internal.CoreInternalAccess.projectedComposition(button, bounds, 0));
        button.animateTransform(null);
        assertNull(org.glavo.oruto.core.internal.CoreInternalAccess.projectedComposition(button, bounds, 0));
    }

    /// Clearing one channel leaves other application tracks intact.
    @Test void clearCompositionChannels() {
        var target = BoxWidget.create();
        var bounds = new Rect(0, 0, 80, 40);
        var opacity = new MotionOpacityTrack(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(1, 0, 0, DURATION, LINEAR, CompositionRepeat.ONCE));
        var zero = new ScalarMotion.Constant(0);
        var clip = new MotionClipTrack(CompositionSlot.allocate().id(), zero, zero,
                new ScalarMotion.Constant(80), new ScalarMotion.Constant(40), zero);
        target.animateClip(clip);
        target.animateOpacity(opacity);
        target.animateTransform(move(10, 0));
        target.animateTransform(null);
        var remaining = Objects.requireNonNull(org.glavo.oruto.core.internal.CoreInternalAccess.projectedComposition(target, bounds, 0));
        assertSame(opacity, remaining.opacityTrack());
        assertSame(clip, remaining.clipTrack());
        target.animateClip(null);
        assertSame(opacity, Objects.requireNonNull(org.glavo.oruto.core.internal.CoreInternalAccess.projectedComposition(target, bounds, 0)).opacityTrack());
        target.animateOpacity(null);
        assertNull(org.glavo.oruto.core.internal.CoreInternalAccess.projectedComposition(target, bounds, 0));
        target.animateClip(clip);
        target.animateClip(null);
        assertNull(org.glavo.oruto.core.internal.CoreInternalAccess.projectedComposition(target, bounds, 0));
    }

    /// A frame at the same commit version can move the entire clickable area.
    @Test void movingButton() {
        for (var mode : RenderThreadingMode.values()) {
            var clock = new AtomicLong();
            var clicks = new AtomicInteger();
            var button = button(clicks);
            button.animateTransform(move(200, 0));
            button.onPointer(EventPhase.AT_TARGET, cx -> {
                assertEquals(150, cx.event().x());
                assertEquals(50, cx.localX());
                assertEquals(20, cx.localY());
            });
            try (var host = new VirtualOutputHost(clock::get, 1);
                 var session = new WindowHostSession(host,
                         host.createWindow(new WindowDescriptor("Translation", SIZE, false, false)),
                         new UIRuntime(), SurfacePresenter.of(new CPUSurfacePresenter()),
                         new ResourceLifecycleTracker(), mode)) {
                session.mount(StackWidget.create().children(button));
                awaitPresentation(session, 1);
                long version = session.runtime().commitVersion();
                clock.set(DURATION / 2);
                host.drainPending();
                awaitPresentation(session, 2);
                assertEquals(version, session.runtime().commitVersion());
                click(session, 150, clock.get());
                assertEquals(1, clicks.get());
                click(session, 20, clock.get());
                assertEquals(1, clicks.get());
                assertNull(session.runtime().lastFailure());
            }
        }
    }

    /// A rounded reveal constrains actual captured clicks and the visual accessibility envelope.
    @Test void animatedClip() {
        var clock = new AtomicLong();
        var clicks = new AtomicInteger();
        var target = button(clicks);
        var zero = new ScalarMotion.Constant(0);
        var right = new ScalarMotion.Tween(20, 100, 0, DURATION, LINEAR, CompositionRepeat.ONCE);
        target.animateClip(new MotionClipTrack(CompositionSlot.allocate().id(), zero, zero, right,
                new ScalarMotion.Constant(40), new ScalarMotion.Constant(20)));
        try (var host = new VirtualOutputHost(clock::get, 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Reveal", SIZE, false, false)),
                     new UIRuntime(), SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(),
                     RenderThreadingMode.INLINE)) {
            session.mount(StackWidget.create().children(target));
            var ui = session.runtime();
            long version = ui.commitVersion();
            clock.set(DURATION / 2);
            host.drainPending();
            var frame = hits(ui);
            var pose = ui.visualPose();
            assertEquals(version, ui.commitVersion());
            int index = frame.entries().indexOf(frame.entry(target, null));
            assertEquals(new Rect(0, 0, 60, 40), frame.visualClippedBounds(index, pose));
            assertFalse(hit(frame, pose, target, 58, 2));
            assertTrue(hit(frame, pose, target, 58, 20));
            click(session, 70, clock.get());
            assertEquals(0, clicks.get());
            click(session, 50, clock.get());
            assertEquals(1, clicks.get());
            ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
            session.commit();
            assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
            assertTrue(hit(hits(ui), ui.visualPose(), target, 90, 20));
            assertFalse(hit(hits(ui), ui.visualPose(), target, 98, 2));
            target.animateClip(null);
            session.commit();
            assertFalse(hits(ui).hasVisualTransforms());
        }
    }

    /// An outer aperture follows the scroll origin and parent transform but excludes both local transforms.
    @Test void nestedVisualDecorators() {
        var target = BoxWidget.create().size(50, 20).style(s -> s.translateX(10));
        target.hitTestPolicy(HitTestPolicy.OPAQUE);
        var constant = new ScalarMotion.Constant(0);
        target.animateClip(new MotionClipTrack(CompositionSlot.allocate().id(), new ScalarMotion.Constant(50),
                new ScalarMotion.Constant(60), new ScalarMotion.Tween(60, 80, 0, DURATION, LINEAR,
                CompositionRepeat.ONCE), new ScalarMotion.Constant(80), constant));
        target.animateTransform(MotionTransformTrack.scale(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(1, 2, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Constant(1), 30, 60));
        var document = StackWidget.create().children(BoxWidget.create().size(240, 400), StackWidget.offset(target, 30, 60));
        var scroll = ScrollViewWidget.of(document).scrollTo(0, 40);
        scroll.fixedSize(160, 100);
        scroll.animateTransform(move(20, 10));
        try (var ui = mount(StackWidget.offset(scroll, 40, 30))) {
            var frame = hits(ui);
            var pose = sample(ui, DURATION);
            int index = frame.entries().indexOf(frame.entry(target, null));
            assertEquals(new Rect(110, 60, 30, 20), frame.visualClippedBounds(index, pose));
            assertEquals(new Point(5, 10), frame.visualLocalPoint(target, null, 120, 70, pose));
            assertTrue(hit(frame, pose, target, 120, 70));
            assertFalse(hit(frame, pose, target, 145, 70));
        }
    }

    /// A failed submission cannot move the interactive area ahead of retained pixels.
    @Test void failedPresentation() {
        var clock = new AtomicLong();
        var attempts = new AtomicInteger();
        var cpu = new CPUSurfacePresenter();
        SurfacePresenter presenter = (surface, scene, pose, damage, id) ->
                attempts.incrementAndGet() == 1 && cpu.present(surface, scene, pose, damage);
        var clicks = new AtomicInteger();
        var button = button(clicks);
        button.animateTransform(move(200, 0));
        try (var host = new VirtualOutputHost(clock::get, 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Retained", SIZE, false, false)),
                     new UIRuntime(), presenter, new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(StackWidget.create().children(button));
            clock.set(DURATION / 2);
            host.drainPending();
            assertTrue(attempts.get() > 1);
            assertEquals(1, session.presentationCount());
            click(session, 150, clock.get());
            assertEquals(0, clicks.get());
            click(session, 20, clock.get());
            assertEquals(1, clicks.get());
        }
    }

    /// Dropping the damage baseline keeps visible geometry until a static frame replaces it.
    @Test void retainUntilReplacement() {
        var clock = new AtomicLong();
        var target = button(new AtomicInteger());
        target.animateTransform(move(200, 0));
        try (var host = new VirtualOutputHost(clock::get, 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Replacement", SIZE, false, false)),
                     new UIRuntime(), SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(),
                     RenderThreadingMode.INLINE)) {
            session.mount(StackWidget.create().children(target));
            var ui = session.runtime();
            var first = ui.visualPose();
            assertEquals(0, first.m02(0));
            clock.set(DURATION);
            host.drainPending();
            var settled = ui.visualPose();
            assertTrue(settled.settled(0));
            assertEquals(200, settled.m02(0));
            assertEquals(0, first.m02(0));
            session.runOnPresentBarrier(() -> {});
            assertSame(settled, ui.visualPose());
            target.animateTransform(null);
            session.commit();
            assertSame(EvaluatedPose.EMPTY, ui.visualPose());
            assertFalse(hits(ui).hasVisualTransforms());
        }
    }

    /// Publishes a single logical snapshot for arbitrary pose samples.
    private static UIRuntime mount(Widget... children) {
        var ui = new UIRuntime();
        ui.configureViewport(SIZE, 1, Color.WHITE);
        ui.mount(StackWidget.create().children(children));
        ui.commitFrame(0);
        return ui;
    }

    /// Returns the hit revision paired with the latest scene.
    private static HitTestSnapshot hits(UIRuntime ui) {
        return Objects.requireNonNull(ui.lastHitTestSnapshot());
    }

    /// Evaluates the latest immutable scene without changing the UI revision.
    private static EvaluatedPose sample(UIRuntime ui, long time) {
        return EvaluatedPose.sample(Objects.requireNonNull(ui.lastScene()).compositionTracks(), time);
    }

    /// Returns whether the given target wins at a point, allowing a container to win on misses.
    private static boolean hit(HitTestSnapshot frame, EvaluatedPose pose, Widget target, float x, float y) {
        int index = frame.hitIndex(x, y, PointerKind.MOUSE, frame.entries().size(), pose);
        return index >= 0 && frame.entries().get(index).widget() == target;
    }

    /// A transform added or removed by a paint-only update must also replace the hit ancestry.
    @Test void clipOutsideTransform() {
        var child = BoxWidget.create().hitTestPolicy(HitTestPolicy.OPAQUE);
        var outer = BoxWidget.create().size(150, 100).clipContent(true).child(child);
        try (var ui = mount(outer)) {
            var previous = hits(ui);
            assertFalse(previous.hasVisualTransforms());
            child.animateTransform(move(100, 0));
            ui.commitFrame(0);
            var frame = hits(ui);
            assertTrue(frame.hasVisualTransforms());
            var pose = sample(ui, DURATION);
            assertTrue(hit(frame, pose, child, 125, 20));
            assertFalse(hit(frame, pose, child, 160, 20));
            assertFalse(hit(frame, pose, child, 20, 20));
            assertTrue(hit(previous, pose, child, 20, 20));
            int index = frame.entries().indexOf(frame.entry(child, null));
            assertEquals(new Rect(100, 0, 50, 100), frame.visualClippedBounds(index, pose));
            child.animateTransform(null);
            ui.commitFrame(0);
            assertFalse(hits(ui).hasVisualTransforms());
            assertTrue(hit(hits(ui), pose, child, 20, 20));
            assertFalse(hit(frame, pose, child, 20, 20));
        }
    }

    /// Elevated untransformed overlays (dialogs, tooltips, popovers) must not disable the static hit-test path.
    @Test void untransformedOverlayKeepsStaticHitTestPath() {
        var content = BoxWidget.create().size(200, 120).hitTestPolicy(HitTestPolicy.OPAQUE);
        var overlay = BoxWidget.create().size(120, 60).hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        var nested = BoxWidget.create().size(200, 120).child(overlay);
        try (var ui = mount(nested, content)) {
            var snapshot = hits(ui);
            assertFalse(snapshot.hasVisualTransforms());
            assertEquals(overlay, snapshot.entries().getLast().widget());
        }
    }

    /// The parent's clip moves with it but does not expand with its scaled child.
    @Test void clipInsideTransform() {
        var child = BoxWidget.create().hitTestPolicy(HitTestPolicy.OPAQUE);
        child.animateTransform(MotionTransformTrack.scale(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(1, 2, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(1, 2, 0, DURATION, LINEAR, CompositionRepeat.ONCE), 50, 20));
        var moving = BoxWidget.create().size(100, 40).clipContent(true).child(child);
        moving.animateTransform(move(100, 0));
        try (var ui = mount(moving)) {
            var frame = hits(ui);
            var pose = sample(ui, DURATION);
            assertEquals(new Rect(50, -20, 200, 80), frame.visualBounds(child, null, pose));
            assertTrue(hit(frame, pose, child, 110, 20));
            assertTrue(hit(frame, pose, child, 190, 20));
            assertFalse(hit(frame, pose, child, 75, 20));
            assertFalse(hit(frame, pose, child, 225, 20));
            assertFalse(hit(frame, pose, child, 150, 50));
        }
    }

    /// The rotated clip's bounding box contains corners where its oversized child must be rejected.
    @Test void rotatedClip() {
        var child = BoxWidget.create().hitTestPolicy(HitTestPolicy.OPAQUE);
        child.animateTransform(MotionTransformTrack.scale(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(1, 4, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(1, 4, 0, DURATION, LINEAR, CompositionRepeat.ONCE), 50, 20));
        var outer = BoxWidget.create().size(100, 40).clipContent(true).child(child);
        outer.animateTransform(MotionTransformTrack.rotation(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(0, (float) Math.PI / 4, 0, DURATION, LINEAR, CompositionRepeat.ONCE), 50, 20));
        try (var ui = mount(outer)) {
            var frame = hits(ui);
            var pose = sample(ui, DURATION);
            assertTrue(Objects.requireNonNull(frame.visualBounds(outer, null, pose)).contains(6, 60));
            assertFalse(hit(frame, pose, child, 6, 60));
            assertTrue(hit(frame, pose, child, 80, 50));
        }
    }

    /// Scaling in scrolled document coordinates must not double the viewport's own offset.
    @Test void scrollOrigin() {
        var target = BoxWidget.create().size(50, 20).hitTestPolicy(HitTestPolicy.OPAQUE);
        target.animateTransform(MotionTransformTrack.scale(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(1, 2, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(1, 2, 0, DURATION, LINEAR, CompositionRepeat.ONCE), 0, 0));
        var document = StackWidget.create().children(BoxWidget.create().size(240, 400), StackWidget.offset(target, 30, 60));
        var scroll = ScrollViewWidget.of(document).scrollTo(0, 40);
        scroll.fixedSize(160, 100);
        scroll.animateTransform(move(20, 10));
        try (var ui = mount(StackWidget.offset(scroll, 40, 30))) {
            var frame = hits(ui);
            var pose = sample(ui, DURATION);
            assertEquals(new Rect(70, 50, 50, 20), Objects.requireNonNull(frame.entry(target, null)).worldBounds());
            assertEquals(new Rect(120, 120, 100, 40), frame.visualBounds(target, null, pose));
            assertEquals(new Point(10, 5), frame.visualLocalPoint(target, null, 140, 130, pose));
            assertTrue(hit(frame, pose, target, 140, 130));
            assertFalse(hit(frame, pose, target, 140, 145));
        }
    }

    /// A rotated control rejects the empty corners of its bounding box and a collapsed control has no inverse.
    @Test void scaleAndRotation() {
        var button = button(new AtomicInteger());
        long slot = CompositionSlot.allocate().id();
        button.animateTransform(MotionTransformTrack.scale(slot,
                new ScalarMotion.Tween(2, 0, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(2, 0, 0, DURATION, LINEAR, CompositionRepeat.ONCE), 50, 20));
        try (var ui = mount(button)) {
            var frame = hits(ui);
            assertTrue(hit(frame, sample(ui, 0), button, 125, 20));
            var collapsed = sample(ui, DURATION);
            assertFalse(hit(frame, collapsed, button, 50, 20));
            assertNull(frame.visualLocalPoint(button, null, 50, 20, collapsed));
            button.animateTransform(MotionTransformTrack.rotation(slot,
                    new ScalarMotion.Tween(0, (float) Math.PI / 4, 0, DURATION, LINEAR, CompositionRepeat.ONCE), 50, 20));
            ui.commitFrame(0);
            var rotated = sample(ui, DURATION);
            var bounds = Objects.requireNonNull(hits(ui).visualBounds(button, null, rotated));
            assertTrue(bounds.contains(6, 60));
            assertFalse(hit(hits(ui), rotated, button, 6, 60));
            assertTrue(hit(hits(ui), rotated, button, 80, 50));
        }
    }

    /// Delivers one pointer sample tagged with the committed hit revision.
    private static PointerEvent pointer(UIRuntime ui, PointerAction action, float x, float y) {
        return new PointerEvent(4_257, PointerKind.MOUSE, action, x, y, DURATION,
                ui.surfaceGeneration(), ui.commitVersion());
    }

    /// A captured thumb follows the inverse of each displayed pose, including a mid-drag translation.
    @Test void capturedSlider() {
        var slider = RangeSlider.of(0, 10, 1, 2, 8);
        slider.fixedSize(120, 40);
        var dx = new ScalarMotion.Tween(0, 120, 0, DURATION, LINEAR, CompositionRepeat.ONCE);
        slider.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                dx, new ScalarMotion.Constant(0)).withScale(new ScalarMotion.Constant(1.5f), new ScalarMotion.Constant(1)));
        try (var ui = mount(slider)) {
            var frame = hits(ui);
            var press = sample(ui, DURATION / 2);
            var drag = sample(ui, DURATION);
            var thumb = Objects.requireNonNull(frame.visualBounds(slider, RangeSlider.LOWER_THUMB, press));
            var track = Objects.requireNonNull(frame.visualBounds(slider, RangeSlider.TRACK, drag));
            var dispatcher = ui.inputDispatcher();
            dispatcher.dispatch(pointer(ui, PointerAction.DOWN, thumb.centerX(), thumb.centerY()), press);
            assertSame(RangeSlider.LOWER_THUMB, Objects.requireNonNull(dispatcher.capturedTarget(4_257)).partId());
            float x = track.x() + .4f * track.width();
            dispatcher.dispatch(pointer(ui, PointerAction.MOVE, x, thumb.centerY()), drag);
            dispatcher.dispatch(pointer(ui, PointerAction.UP, x, thumb.centerY()), drag);
            assertEquals(4, slider.lower());
            assertEquals(8, slider.upper());
            assertNull(dispatcher.capturedTarget(4_257));
        }
    }

    /// Tap completion uses the displayed target on release while callbacks retain viewport coordinates.
    @Test void gestureRelease() {
        var taps = new AtomicInteger();
        var target = BoxWidget.create().size(80, 40).addGestureRecognizer(TapGestureRecognizer.onTap(event -> {
            assertEquals(120, event.x());
            taps.incrementAndGet();
        }));
        target.animateTransform(move(200, 0));
        try (var ui = mount(target)) {
            var dispatcher = ui.inputDispatcher();
            var pose = sample(ui, DURATION / 2);
            dispatcher.dispatch(pointer(ui, PointerAction.DOWN, 120, 20), pose);
            dispatcher.dispatch(pointer(ui, PointerAction.UP, 120, 20), pose);
            assertEquals(1, taps.get());
            dispatcher.dispatch(pointer(ui, PointerAction.DOWN, 120, 20), pose);
            dispatcher.dispatch(pointer(ui, PointerAction.UP, 120, 20), sample(ui, DURATION));
            assertEquals(1, taps.get());
        }
    }

    /// An animated barrier frees the original target and blocks the new one on the same commit.
    @Test void movingBarrier() {
        var left = new AtomicInteger();
        var right = new AtomicInteger();
        var first = button(left);
        var second = StackWidget.offset(button(right), 100, 0);
        var barrier = BoxWidget.create().size(100, 40).hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        barrier.animateTransform(move(100, 0));
        try (var ui = mount(first, second, barrier)) {
            var frame = hits(ui);
            var pose = sample(ui, DURATION);
            assertTrue(frame.isBlocked(first, null, sample(ui, 0)));
            assertFalse(frame.isBlocked(first, null, pose));
            assertTrue(frame.isBlocked(second, null, pose));
            for (int x : new int[]{20, 120}) {
                ui.inputDispatcher().dispatch(pointer(ui, PointerAction.DOWN, x, 20), pose);
                ui.inputDispatcher().dispatch(pointer(ui, PointerAction.UP, x, 20), pose);
            }
            assertEquals(1, left.get());
            assertEquals(0, right.get());
            assertNull(ui.inputDispatcher().activePose());
        }
    }

    /// Reduced motion bakes the endpoint into the scene and the hit revision simultaneously.
    @Test void reducedMotion() {
        var clicks = new AtomicInteger();
        var button = button(clicks);
        button.animateTransform(move(200, 0));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(SIZE, 1, Color.WHITE);
            ui.mount(StackWidget.create().children(button), Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(0);
            assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
            assertTrue(hits(ui).hasVisualTransforms());
            assertEquals(new Rect(200, 0, 100, 40), hits(ui).visualBounds(button, null, null));
            for (int x : new int[]{250, 50}) {
                ui.inputDispatcher().dispatch(pointer(ui, PointerAction.DOWN, x, 20));
                ui.inputDispatcher().dispatch(pointer(ui, PointerAction.UP, x, 20));
            }
            assertEquals(1, clicks.get());
            assertTrue(hit(hits(ui), EvaluatedPose.EMPTY, button, 250, 20));
            assertFalse(hit(hits(ui), EvaluatedPose.EMPTY, button, 50, 20));
        }
    }

    /// Uses identical call sites in warmup and measurement.
    private static void dispatchMany(InputDispatcher dispatcher, PointerEvent event, EvaluatedPose pose, int count) {
        for (int i = 0; i < count; i++) dispatcher.dispatch(event, pose);
    }

    /// Steady-state moves through two nested transforms and a clip do not allocate.
    @Test void zeroMoveAllocation() {
        var counter = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(counter.isThreadAllocatedMemorySupported());
        if (!counter.isThreadAllocatedMemoryEnabled()) counter.setThreadAllocatedMemoryEnabled(true);
        var events = new AtomicInteger();
        var target = BoxWidget.create().onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.localX() == 50 && cx.localY() == 20) events.incrementAndGet();
        });
        target.animateTransform(MotionTransformTrack.scale(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(1, 2, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Tween(1, 2, 0, DURATION, LINEAR, CompositionRepeat.ONCE), 50, 20));
        var parent = BoxWidget.create().size(100, 40).clipContent(true).child(target);
        parent.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(0, 200, 0, DURATION, LINEAR, CompositionRepeat.ONCE),
                new ScalarMotion.Constant(0)));
        try (var ui = mount(parent)) {
            var pose = sample(ui, DURATION / 2);
            var move = pointer(ui, PointerAction.MOVE, 150, 20);
            var dispatcher = ui.inputDispatcher();
            assertTrue(counter.getCurrentThreadAllocatedBytes() >= 0);
            dispatchMany(dispatcher, move, pose, 30_000);
            long before = counter.getCurrentThreadAllocatedBytes();
            dispatchMany(dispatcher, move, pose, 10_000);
            long allocated = counter.getCurrentThreadAllocatedBytes() - before;
            assertEquals(40_000, events.get());
            assertEquals(0L, allocated);
        }
    }
}
