package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.*;
import org.glavo.oruto.core.component.MovableContent;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises immutable exit snapshots and live transfers on a manually driven frame pump.
@NotNullByDefault
final class PresenceAndSharedElementTest {
    /// Nonzero host epoch distinguishes absolute deadlines from durations.
    private static final long START = 5_000_000_000L;
    /// One second of motion makes intermediate positions exact.
    private static final long SECOND = 1_000_000_000L;
    /// Predictable motion for checking edge alignment and pruning.
    private static final TweenTransition LINEAR = new TweenTransition(SECOND, Easing.LINEAR);
    /// Single black texel owned by the resource tracker in the exit test.
    private static final ImageResourceId IMAGE = new ImageResourceId(17);

    /// Retained CPU pixels, live input and deadline delivery share one virtual clock.
    @NotNullByDefault
    private static final class Rig implements AutoCloseable {
        /// Manual host time.
        final AtomicLong clock = new AtomicLong(START);
        /// Owner-thread event loop.
        final VirtualOutputHost host = new VirtualOutputHost(clock::get, 1);
        /// Opaque white background spanning both shared-element routes.
        final VirtualOutputSurface surface = host.createWindow(
                new WindowDescriptor("Presence", new Size(560, 360), false, false));
        /// Resource registrations outlive the departing widget.
        final ResourceLifecycleTracker resources = new ResourceLifecycleTracker();
        /// UI writer and logical commit count.
        final UIRuntime ui = new UIRuntime();
        /// Host-backed inline presentation.
        final WindowHostSession session;

        /// Installs a real image resolver for the resource-lifetime assertion.
        Rig() {
            var data = MemorySegment.ofArray(new byte[]{0, 0, 0, -1});
            var texel = new SceneImageView(data, 1, 1, 4, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            var lookup = new SceneRenderResources(key -> IMAGE.equals(key) ? texel : null, GlyphOutlineResolver.EMPTY);
            session = new WindowHostSession(host, surface, ui, SurfacePresenter.of(new CPUSurfacePresenter(lookup)),
                    resources, RenderThreadingMode.INLINE);
        }

        /// Last successful logical publication.
        Scene scene() { return Objects.requireNonNull(ui.lastScene()); }

        /// Samples the current logical geometry with the displayed visual pose.
        Rect visual(Widget widget) {
            return Objects.requireNonNull(Objects.requireNonNull(ui.lastHitTestSnapshot())
                    .visualBounds(widget, null, ui.visualPose()));
        }

        /// Reads the first channel of a grayscale pixel.
        int pixel(int x, int y) {
            return Byte.toUnsignedInt(surface.lastPresentedPixels().get(ValueLayout.JAVA_BYTE, (y * 560L + x) * 4));
        }

        /// Advances only the renderer, without a logical commit or UI frame subscription.
        void present(long elapsed) {
            long version = ui.commitVersion();
            long frames = session.presentationCount();
            clock.set(START + elapsed);
            host.drainPending();
            assertTrue(session.presentationCount() > frames);
            assertEquals(version, ui.commitVersion());
            assertFalse(ui.hasPendingWork());
            assertEquals(0, ui.activeTickers());
            assertNull(ui.lastFailure());
        }

        /// Delivers a single raw pointer phase.
        void pointer(HostPointerAction action, float x, float y) {
            pointer(HostPointerKind.MOUSE, action, x, y);
        }

        /// Touch input leaves no stationary mouse hover to invalidate styles at flight retirement.
        void pointer(HostPointerKind kind, HostPointerAction action, float x, float y) {
            session.onPointerEvent(new HostPointerEvent(1, kind, action,
                    x, y, 0, 0, 1, action == HostPointerAction.DOWN ? 1 : 0, 0, clock.get()));
        }

        /// Clicks through the normal visual input route.
        void click(float x, float y) {
            pointer(HostPointerAction.DOWN, x, y);
            pointer(HostPointerAction.UP, x, y);
        }

        /// A deadline removes all finished overlays in a single publication.
        void expire(long deadline) {
            assertEquals(deadline, ui.nextDeadlineNanos());
            long version = ui.commitVersion();
            clock.set(deadline);
            // Delivery posts the paint wakeup for the next turn of the virtual event loop.
            host.drainPending();
            host.drainPending();
            assertEquals(version + 1, ui.commitVersion());
            assertEquals(0, ui.activeTickers());
            assertNull(ui.lastFailure());
        }

        /// No timer, active animation, or orphaned wakeup may survive retirement.
        void assertIdle() {
            assertEquals(Long.MAX_VALUE, ui.nextDeadlineNanos());
            assertFalse(scene().compositionTracks().hasActiveTracks(clock.get()));
            long count = session.presentationCount();
            surface.resetWakeupCount();
            clock.addAndGet(SECOND);
            host.drainPending();
            assertEquals(count, session.presentationCount());
            assertEquals(0, surface.wakeupCount());
            assertFalse(ui.hasPendingWork());
            assertNull(ui.lastFailure());
        }

        /// Shuts down the frame pump before closing its host.
        @Override public void close() {
            try (host) { session.close(); }
        }
    }

    /// Composite descriptors reverse all channels and agree with the renderer's exact spring cutoff.
    @Test void combinedPresence() {
        var bounds = new Rect(10, 20, 120, 60);
        var presence = PresenceTransition.slideRelative(Edge.LEFT)
                .combinedWith(PresenceTransition.slide(Edge.TOP, 12))
                .combinedWith(PresenceTransition.clipReveal(Edge.BOTTOM))
                .combinedWith(PresenceTransition.scale(.8f))
                .combinedWith(PresenceTransition.fade()).withTransition(LINEAR);
        assertEquals(SECOND, presence.maxDurationNanos(bounds));
        assertEquals(0, PresenceTransition.NONE.maxDurationNanos());
        for (boolean entering : new boolean[]{true, false}) {
            var binding = presence.binding(bounds, START, entering);
            var transform = assertInstanceOf(MotionTransformTrack.class, binding.transformTrack());
            var clip = assertInstanceOf(MotionClipTrack.class, binding.clipTrack());
            var opacity = assertInstanceOf(MotionOpacityTrack.class, binding.opacityTrack());
            long time = START + SECOND / 4;
            float visible = entering ? .25f : .75f;
            assertEquals(visible, opacity.opacity().sample(time));
            assertEquals(-120 * (1 - visible), transform.translateX().sample(time));
            assertEquals(-12 * (1 - visible), transform.translateY().sample(time));
            assertEquals(.8f + .2f * visible, transform.scaleX().sample(time), .0001f);
            assertEquals(80 - 60 * visible, clip.top().sample(time));
            assertEquals(80, clip.bottom().sample(time));

            var spring = presence.withSpring(SpringSpec.SMOOTH);
            var motion = spring.binding(bounds, START, entering);
            var tracks = new CompositionTrackTable.Builder()
                    .add(Objects.requireNonNull(motion.transformTrack()))
                    .add(Objects.requireNonNull(motion.opacityTrack()))
                    .add(Objects.requireNonNull(motion.clipTrack())).build();
            long deadline = START + spring.maxDurationNanos(bounds);
            assertTrue(tracks.hasActiveTracks(deadline - 1));
            assertFalse(tracks.hasActiveTracks(deadline));
        }
    }

    /// The old scope dies immediately while the last recorded image remains pinned through the fade.
    @Test void exitLifetime() {
        try (var rig = new Rig()) {
            var released = new AtomicInteger();
            var disposed = new AtomicInteger();
            var clicks = new AtomicInteger();
            rig.resources.registerOwned(ResourceKey.of(IMAGE), released::incrementAndGet);
            var image = ImageWidget.of(IMAGE, new Size(40, 40)).sampling(ImageSampling.NEAREST);
            var button = Button.of("", clicks::incrementAndGet);
            button.fixedSize(80, 40);
            var row = RowWidget.create().children(image, button).transition(PresenceTransition.fade());
            var root = StackWidget.create().children(row);
            rig.session.mount(root);
            row.mountScope().onDispose(disposed::incrementAndGet);
            assertFalse(rig.scene().hasCompositionTracks());
            assertEquals(0, rig.pixel(20, 20));
            long version = rig.ui.commitVersion();
            rig.ui.withAnimation(LINEAR, () -> root.children(BoxWidget.create()));
            rig.session.commit();
            assertEquals(version + 1, rig.ui.commitVersion());
            assertEquals(1, disposed.get());
            assertFalse(row.isMounted());
            assertFalse(button.isMounted());
            assertNull(Objects.requireNonNull(rig.ui.lastHitTestSnapshot()).entry(button, null));
            assertNull(rig.ui.sceneProjector().lastNode(row));
            assertTrue(rig.scene().imageDependencies().contains(IMAGE));
            assertEquals(0, rig.resources.collectReclaimable());
            assertEquals(0, released.get());
            rig.present(SECOND / 2);
            int pixel = rig.pixel(20, 20);
            assertTrue(pixel > 0 && pixel < 255);
            rig.click(60, 20);
            rig.session.commit();
            assertEquals(0, clicks.get());
            assertEquals(0, rig.resources.collectReclaimable());
            rig.expire(START + SECOND);
            assertFalse(rig.scene().imageDependencies().contains(IMAGE));
            assertEquals(255, rig.pixel(20, 20));
            rig.resources.collectReclaimable();
            assertEquals(1, released.get());
            assertEquals(0, rig.resources.activeResourceCount());
            rig.assertIdle();
        }
    }

    /// A pressed control releases focus and capture at removal, before its frozen pixels disappear.
    @Test void retirePressedControl() {
        try (var rig = new Rig()) {
            var clicks = new AtomicInteger();
            var button = Button.of("", clicks::incrementAndGet);
            button.fixedSize(80, 40);
            button.transition(PresenceTransition.fade());
            var root = StackWidget.create().children(button);
            rig.session.mount(root);
            rig.pointer(HostPointerAction.DOWN, 60, 20);
            assertNotNull(rig.ui.inputDispatcher().capturedTarget(1));
            assertSame(button, Objects.requireNonNull(rig.ui.focusManager().currentFocus()).widget());

            rig.ui.withAnimation(LINEAR, () -> root.children(BoxWidget.create()));
            rig.session.commit();
            assertFalse(button.isMounted());
            assertEquals(START + SECOND, rig.ui.nextDeadlineNanos());
            assertNull(rig.ui.inputDispatcher().capturedTarget(1));
            assertNull(rig.ui.focusManager().currentFocus());
            rig.pointer(HostPointerAction.UP, 60, 20);
            assertEquals(0, clicks.get());
        }
    }

    /// The interactive area belongs to the displayed enter pose, including its reveal clip.
    @Test void enterAtVisualPosition() {
        try (var rig = new Rig()) {
            var root = StackWidget.create();
            rig.session.mount(root);
            var clicks = new AtomicInteger();
            var button = Button.of("", clicks::incrementAndGet);
            button.fixedSize(100, 24);
            StackWidget.offset(button, 60, 80);
            button.transition(PresenceTransition.slide(Edge.TOP, 40)
                    .combinedWith(PresenceTransition.clipReveal(Edge.LEFT)), null);
            rig.ui.withAnimation(LINEAR, () -> root.children(button));
            rig.session.commit();
            rig.present(SECOND / 2);
            assertEquals(new Rect(60, 60, 100, 24), rig.visual(button));
            rig.click(145, 68);
            assertEquals(0, clicks.get());
            rig.click(80, 68);
            assertEquals(1, clicks.get());
        }
    }

    /// The frozen document origin and viewport clip stay in force after the row is detached.
    @Test void exitInsideScroll() {
        try (var rig = new Rig()) {
            var item = BoxWidget.create().size(80, 60).style(s -> s.bg(Color.BLACK));
            item.transition(null, PresenceTransition.fade().withTransition(LINEAR));
            var spacer = BoxWidget.create().size(100, 400);
            var document = StackWidget.create().children(spacer, StackWidget.offset(item, 10, 10));
            var viewport = ScrollViewWidget.of(document).scrollTo(0, 40);
            viewport.fixedSize(100, 80);
            rig.session.mount(StackWidget.create().children(StackWidget.offset(viewport, 40, 30)));
            assertEquals(new Rect(50, 0, 80, 60), rig.visual(item));
            assertEquals(0, rig.pixel(70, 45));
            document.children(spacer);
            rig.session.commit();
            rig.present(SECOND / 2);
            assertEquals(255, rig.pixel(70, 20));
            assertEquals(255, rig.pixel(70, 65));
            int fading = rig.pixel(70, 45);
            assertTrue(fading > 0 && fading < 255);
            rig.expire(START + SECOND);
            assertEquals(255, rig.pixel(70, 45));
        }
    }

    /// Different lifetimes share one earliest deadline, including an unpaired shared source.
    @Test void staggeredRetirement() {
        try (var rig = new Rig()) {
            var fade = PresenceTransition.fade().withTransition(LINEAR);
            var slow = BoxWidget.create().size(60, 40).style(s -> s.bg(Color.BLACK)).transition(null, fade)
                    .sharedElement(SharedElementKey.of("unpaired"));
            var fast = BoxWidget.create().size(60, 40).style(s -> s.bg(Color.BLACK))
                    .transition(null, fade.withTransition(new TweenTransition(SECOND / 2, Easing.LINEAR)));
            var root = RowWidget.create().children(slow, fast);
            rig.session.mount(root);
            root.children(BoxWidget.create());
            rig.session.commit();
            rig.expire(START + SECOND / 2);
            int fading = rig.pixel(30, 20);
            assertTrue(fading > 0 && fading < 255);
            assertEquals(255, rig.pixel(90, 20));
            rig.expire(START + SECOND);
            assertEquals(255, rig.pixel(30, 20));
            rig.assertIdle();
        }
    }

    /// Shared elements occupy the exact source rectangle on the first frame, outside the target clip.
    @Test void crossTreeAndReverse() {
        try (var rig = new Rig()) {
            var key = SharedElementKey.of("hero");
            var tile = BoxWidget.create().size(80, 60).style(s -> s.bg(Color.BLACK)).sharedElement(key);
            var detail = BoxWidget.create().size(300, 200).style(s -> s.bg(Color.WHITE)).sharedElement(key);
            var first = StackWidget.create().children(StackWidget.offset(tile, 10, 10));
            var expanded = BoxWidget.create().size(300, 200).clipContent(true).child(detail);
            var second = StackWidget.create().children(StackWidget.offset(expanded, 200, 120));
            var root = StackWidget.create().children(first);
            rig.session.mount(root);
            var start = rig.visual(tile);
            assertEquals(new Rect(10, 10, 80, 60), start);
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> root.children(second));
            rig.session.commit();
            assertFalse(tile.isMounted());
            assertTrue(detail.isMounted());
            assertBounds(start, rig.visual(detail));
            assertEquals(0, rig.pixel(50, 40));
            assertEquals(2, rig.scene().compositionTracks().tracks().stream()
                    .filter(track -> track instanceof MotionOpacityTrack).count());
            assertEquals(1, rig.scene().compositionTracks().tracks().stream()
                    .filter(track -> track instanceof MotionTransformTrack).count());
            rig.present(80_000_000);
            var midway = rig.visual(detail);
            assertTrue(midway.x() > start.x() && midway.x() < 200);
            assertTrue(midway.width() > start.width() && midway.width() < 300);
            int mixed = rig.pixel((int) midway.centerX(), (int) midway.centerY());
            assertTrue(mixed > 0 && mixed < 255);
            assertEquals(255, rig.pixel(12, 12));

            long now = rig.clock.get();
            long epsilon = 100_000;
            var previous = EvaluatedPose.sample(rig.scene().compositionTracks(), now - epsilon);
            var hits = Objects.requireNonNull(rig.ui.lastHitTestSnapshot());
            var before = Objects.requireNonNull(hits.visualBounds(detail, null, previous));
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> root.children(first));
            rig.session.commit();
            assertFalse(detail.isMounted());
            assertTrue(tile.isMounted());
            assertBounds(midway, rig.visual(tile));
            var next = EvaluatedPose.sample(rig.scene().compositionTracks(), now + epsilon);
            var reversed = Objects.requireNonNull(rig.ui.lastHitTestSnapshot());
            var after = Objects.requireNonNull(reversed.visualBounds(tile, null, next));
            assertTrue(midway.x() > before.x());
            assertEquals(midway.x() - before.x(), after.x() - midway.x(), .002f);
            assertEquals(midway.y() - before.y(), after.y() - midway.y(), .002f);
            long deadline = rig.ui.nextDeadlineNanos();
            assertTrue(deadline > now && deadline < Long.MAX_VALUE);
            rig.expire(deadline);
            assertBounds(start, rig.visual(tile));
            assertEquals(0, rig.pixel(50, 40));
            rig.assertIdle();
        }
    }

    /// Floating-point pivot multiplication may displace an edge by a few ulps.
    private static void assertBounds(Rect expected, Rect actual) {
        assertEquals(expected.x(), actual.x(), .001f);
        assertEquals(expected.y(), actual.y(), .001f);
        assertEquals(expected.width(), actual.width(), .001f);
        assertEquals(expected.height(), actual.height(), .001f);
    }

    /// A live move retains child state, identity and subscriptions with or without an explicit live key.
    @Test void liveTransfer() {
        for (boolean keyed : new boolean[]{false, true}) {
            try (var rig = new Rig()) {
                var clicks = new AtomicInteger();
                var button = Button.of("", clicks::incrementAndGet);
                button.fixedSize(80, 40);
                var live = new MovableContent(button);
                if (keyed) live.sharedElement(new SharedElementSpec(
                        SharedElementKey.of("demo", 42), LINEAR, SharedElementMode.LIVE_TRANSFER, true));
                var from = StackWidget.create().children(live);
                var to = StackWidget.create();
                var sibling = Button.of("", () -> fail("A sibling intercepted the elevated branch"));
                sibling.fixedSize(80, 40);
                rig.session.mount(StackWidget.create().children(StackWidget.offset(from, 10, 10), StackWidget.offset(to, 210, 110),
                        StackWidget.offset(sibling, 110, 60)));
                var id = live.mountId();
                var childId = button.mountId();
                var scope = button.mountScope();
                rig.pointer(HostPointerKind.TOUCH, HostPointerAction.DOWN, 50, 30);
                rig.pointer(HostPointerKind.TOUCH, HostPointerAction.UP, 50, 30);
                assertEquals(1, clicks.get());
                if (keyed) live.moveTo(to);
                else rig.ui.withAnimation(LINEAR, () -> live.moveTo(to));
                rig.session.commit();
                assertSame(to, live.parent());
                assertSame(scope, button.mountScope());
                assertEquals(id, live.mountId());
                assertEquals(childId, button.mountId());
                assertEquals(new Rect(10, 10, 80, 40), rig.visual(button));
                assertTrue(rig.scene().compositionTracks().tracks().stream()
                        .anyMatch(track -> track instanceof MotionTransformTrack));
                rig.present(SECOND / 2);
                assertEquals(new Rect(110, 60, 80, 40), rig.visual(button));
                rig.pointer(HostPointerKind.TOUCH, HostPointerAction.DOWN, 150, 80);
                rig.pointer(HostPointerKind.TOUCH, HostPointerAction.UP, 150, 80);
                assertEquals(2, clicks.get());
                // Publish the click's pseudo-state changes before advancing to the cleanup alarm.
                rig.session.commit();
                assertEquals(new Rect(110, 60, 80, 40), rig.visual(button));
                rig.expire(START + SECOND);
                assertEquals(new Rect(210, 110, 80, 40), rig.visual(button));
                assertSame(scope, button.mountScope());
                assertEquals(id, live.mountId());
                rig.assertIdle();
            }
        }
    }

    /// Only an explicit transaction animates the first root. A later root swap captures the old generation.
    @Test void rootReplacement() {
        try (var rig = new Rig()) {
            var slide = PresenceTransition.slide(Edge.LEFT, 40);
            var box = BoxWidget.create().size(80, 40).style(s -> s.bg(Color.BLACK)).transition(slide, PresenceTransition.fade());
            var root = StackWidget.create().children(StackWidget.offset(box, 60, 20));
            rig.ui.withAnimation(LINEAR, () -> rig.ui.mount(root));
            rig.session.commit();
            assertEquals(20, rig.visual(box).x());
            rig.present(SECOND / 2);
            assertEquals(40, rig.visual(box).x());
            rig.ui.withAnimation(LINEAR, () -> rig.ui.mount(StackWidget.create()));
            rig.session.commit();
            assertFalse(box.isMounted());
            assertEquals(0, rig.pixel(45, 30));
            rig.present(SECOND);
            int pixel = rig.pixel(45, 30);
            assertTrue(pixel > 0 && pixel < 255);
            rig.expire(START + SECOND + SECOND / 2);
            assertEquals(255, rig.pixel(45, 30));
            rig.assertIdle();
        }
    }

    /// Neither the snapshot nor its cleanup alarm may leak from a rejected scene.
    @Test void rejectedProjection() {
        try (var rig = new Rig()) {
            var row = BoxWidget.create().size(60, 40).style(s -> s.bg(Color.BLACK)).transition(PresenceTransition.fade());
            var root = StackWidget.create().children(row);
            rig.session.mount(root);
            var published = rig.scene();
            rig.ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> { throw new IllegalStateException("Rejected"); });
            rig.ui.withAnimation(LINEAR, () -> root.children(BoxWidget.create()));
            assertThrows(IllegalStateException.class, () -> rig.ui.commitFrame(START));
            assertSame(published, rig.scene());
            assertEquals(Long.MAX_VALUE, rig.ui.nextDeadlineNanos());
            rig.ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {});
            root.children(BoxWidget.create());
            rig.session.commit();
            assertFalse(rig.scene().hasCompositionTracks());
            assertEquals(255, rig.pixel(30, 20));
            rig.assertIdle();
        }
    }

    /// Reduced motion, explicit suppression and a disabled subtree snap both presence and paired motion.
    @Test void suppression() {
        for (int mode = 0; mode < 3; mode++) {
            try (var rig = new Rig()) {
                var key = SharedElementKey.of("hero");
                var fade = PresenceTransition.fade().combinedWith(PresenceTransition.scale(.8f));
                var source = BoxWidget.create().size(60, 40).transition(fade).sharedElement(key);
                var departing = BoxWidget.create().size(60, 40).style(s -> s.bg(Color.BLACK)).transition(fade);
                var next = BoxWidget.create().size(100, 60).transition(fade).sharedElement(key);
                var arriving = BoxWidget.create().size(50, 30).transition(fade);
                var row = RowWidget.create().children(source, departing);
                if (mode == 2) row.transactionPolicy(TransactionPolicy.DISABLE_ALL);
                rig.session.mount(row, Environment.empty().with(Environment.REDUCED_MOTION, mode == 0));
                Runnable change = () -> row.children(arriving, next);
                if (mode == 1) rig.ui.withoutAnimation(change);
                else rig.ui.withAnimation(LINEAR, change);
                rig.session.commit();
                assertFalse(source.isMounted());
                assertTrue(next.isMounted());
                assertEquals(new Rect(50, 0, 100, 60), rig.visual(next));
                assertFalse(rig.scene().hasCompositionTracks());
                assertEquals(255, rig.pixel(80, 20));
                rig.assertIdle();
            }
        }
    }
}
