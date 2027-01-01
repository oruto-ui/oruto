package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.*;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/// Causal mutation scopes and layout motion sampled between logical publications.
@NotNullByDefault
final class AnimationTransactionAndFlipTest {
    /// A nonzero origin detects implicit assumptions about the first frame timestamp.
    private static final long START = 5_000_000_000L;
    /// One second makes intermediate samples easy to compare.
    private static final TweenTransition LINEAR = new TweenTransition(1_000_000_000L, Easing.LINEAR);

    /// Real input, retained pixels and independent presentations on a deterministic clock.
    @NotNullByDefault
    private static final class Rig implements AutoCloseable {
        /// Unscaled frame time.
        final AtomicLong clock = new AtomicLong(START);
        /// Host with a manual event loop.
        final VirtualOutputHost host = new VirtualOutputHost(clock::get, 1);
        /// A white surface large enough for both row and column placements.
        final VirtualOutputSurface surface = host.createWindow(
                new WindowDescriptor("Layout", new Size(480, 320), false, false));
        /// Publishes one logical snapshot per change.
        final UIRuntime ui = new UIRuntime();
        /// Allows deterministic sampling through the normal frame pump.
        final WindowHostSession session = new WindowHostSession(host, surface, ui,
                SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);

        /// The descriptors attached to the last accepted scene.
        CompositionTrackTable tracks() {
            return Objects.requireNonNull(ui.lastScene()).compositionTracks();
        }

        /// Bounds presented to input and accessibility, including any aperture.
        Rect visible(Widget target) {
            var hits = Objects.requireNonNull(ui.lastHitTestSnapshot());
            int index = hits.entries().indexOf(hits.entry(target, null));
            return hits.visualClippedBounds(index, ui.visualPose());
        }

        /// Samples a single grayscale component.
        int pixel(int x, int y) {
            return Byte.toUnsignedInt(surface.lastPresentedPixels().get(ValueLayout.JAVA_BYTE, (y * 480L + x) * 4));
        }

        /// Advances only the compositor, with no UI work for intermediate positions.
        void present(long elapsed) {
            long version = ui.commitVersion();
            long frames = session.presentationCount();
            clock.set(START + elapsed);
            host.drainPending();
            assertEquals(frames + 1, session.presentationCount());
            assertEquals(version, ui.commitVersion());
            assertFalse(ui.hasPendingWork());
            assertEquals(0, ui.activeTickers());
        }

        /// Verifies that the settled compositor no longer schedules work.
        void assertParked() {
            long version = ui.commitVersion();
            long frames = session.presentationCount();
            surface.resetWakeupCount();
            clock.addAndGet(1_000_000_000L);
            host.drainPending();
            assertEquals(0, surface.wakeupCount());
            assertEquals(frames, session.presentationCount());
            assertEquals(version, ui.commitVersion());
            assertFalse(tracks().hasActiveTracks(clock.get()));
            assertNull(ui.lastFailure());
        }

        /// Both phases must use visual coordinates.
        void click(float x, float y) {
            for (var action : List.of(HostPointerAction.DOWN, HostPointerAction.UP)) {
                session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action,
                        x, y, 0, 0, 1, action == HostPointerAction.DOWN ? 1 : 0, 0, clock.get()));
            }
        }

        /// Releases the session before closing its event loop.
        @Override public void close() {
            try (host) { session.close(); }
        }
    }

    /// A surrounding signal batch must preserve the scope of each write, even on one widget.
    @Test void causalStyleBindings() {
        try (var rig = new Rig()) {
            var alpha = Signal.of(1f);
            var x = Signal.of(0f);
            var other = Signal.of(1f);
            var a = BoxWidget.create().size(40, 40).style(s -> s.bg(Color.BLACK).opacity(alpha::get).translateX(x::get));
            var b = BoxWidget.create().size(40, 40).style(s -> s.opacity(other::get));
            rig.session.mount(RowWidget.create().children(a, b));
            rig.ui.runEventBatch(() -> Signal.batch(() -> {
                rig.ui.withAnimation(SpringSpec.SNAPPY, () -> alpha.set(.25f));
                x.set(12f);
                other.set(.5f);
            }));
            rig.session.commit();
            var fade = assertInstanceOf(MotionOpacityTrack.class, rig.tracks().tracks().getFirst());
            assertEquals(1, rig.tracks().size());
            assertEquals(org.glavo.oruto.core.internal.CoreInternalAccess.styleOpacitySlot(a), fade.slotId());
            assertInstanceOf(ScalarMotion.Spring.class, fade.opacity());
            assertEquals(.25f, fade.opacity().endpointValue());
            assertEquals(.5f, b.presented(StyleKey.OPACITY));
            assertEquals(12f, rig.visible(a).x());
            rig.present(80_000_000);
            rig.present(3_000_000_000L);
            rig.assertParked();

            rig.ui.runEventBatch(() -> alpha.set(.75f));
            rig.session.commit();
            assertTrue(rig.tracks().isEmpty());
            assertEquals(.75f, a.presented(StyleKey.OPACITY));
        }
    }

    /// A first declaration on an existing mount starts from its default, but a new mount snaps.
    @Test void lateDeclaration() {
        try (var rig = new Rig()) {
            var card = BoxWidget.create().size(40, 40);
            var row = RowWidget.create().children(card);
            rig.session.mount(row);
            var added = BoxWidget.create().size(40, 40).style(s -> s.opacity(.3f));
            rig.ui.withAnimation(LINEAR, () -> {
                card.style(s -> s.opacity(.5f));
                row.children(card, added);
            });
            rig.session.commit();
            var fade = assertInstanceOf(MotionOpacityTrack.class, rig.tracks().tracks().getFirst());
            assertEquals(1, rig.tracks().size());
            assertEquals(org.glavo.oruto.core.internal.CoreInternalAccess.styleOpacitySlot(card), fade.slotId());
            assertEquals(1f, fade.opacity().sample(START));
            assertEquals(.5f, fade.opacity().endpointValue());
            assertEquals(.3f, added.presented(StyleKey.OPACITY));
        }
    }

    /// Model effects and local transition overrides retain their separate causal contexts.
    @Test void nestedScopesAndPolicies() {
        try (var rig = new Rig()) {
            var selected = Signal.ofBoolean(false);
            /// Models a deferred pseudo-state update.
            @NotNullByDefault
            class Model extends ContainerWidget {
                /// The host schedules this effect during reactive propagation.
                @Override protected void onMount() {
                    watchPseudoState(PseudoState.HOVERED, selected::get);
                }
            }
            var model = new Model();
            model.fixedSize(40, 40);
            model.style(s -> s.opacity(1).pseudo(PseudoState.HOVERED, h -> h.opacity(.5f)));
            var alpha = Signal.of(1f);
            var local = BoxWidget.create().size(40, 40).style(s -> s.bg(Color.BLACK).opacity(alpha::get).translateX(alpha::get)
                    .transition(StyleKey.OPACITY, LINEAR));
            var suppressed = BoxWidget.create().size(40, 40).style(s -> s.opacity(alpha::get)
                    .transition(StyleKey.OPACITY, LINEAR));
            var boundary = RowWidget.create().children(local).transactionPolicy(TransactionPolicy.IGNORE_IMPLICIT);
            suppressed.transactionPolicy(TransactionPolicy.DISABLE_ALL);
            rig.session.mount(RowWidget.create().children(model, boundary, suppressed));
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> {
                alpha.set(.25f);
                model.withAnimation(AnimationTransaction.tween(Duration.ofMillis(250), Easing.EASE_OUT),
                        () -> selected.set(true));
            });
            rig.session.commit();
            assertEquals(2, rig.tracks().size());
            var inner = assertInstanceOf(MotionOpacityTrack.class, rig.tracks().find(org.glavo.oruto.core.internal.CoreInternalAccess.styleOpacitySlot(model)));
            assertEquals(250_000_000L, assertInstanceOf(ScalarMotion.Tween.class, inner.opacity()).durationNanos());
            var explicit = assertInstanceOf(MotionOpacityTrack.class, rig.tracks().find(org.glavo.oruto.core.internal.CoreInternalAccess.styleOpacitySlot(local)));
            assertEquals(1_000_000_000L, assertInstanceOf(ScalarMotion.Tween.class, explicit.opacity()).durationNanos());
            assertEquals(.25f, local.presented(StyleKey.TRANSLATE_X));
            assertEquals(.25f, suppressed.presented(StyleKey.OPACITY));
            rig.present(50_000_000);
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> local.withoutAnimation(() -> {
                selected.set(false);
                alpha.set(.75f);
            }));
            rig.session.commit();
            assertTrue(rig.tracks().isEmpty());
            assertEquals(.75f, local.presented(StyleKey.OPACITY));
            assertEquals(1f, model.presented(StyleKey.OPACITY));
        }
    }

    /// Paint properties without compositor channels keep interpolating after the originating scope exits.
    @Test void implicitPaintTransition() {
        try (var rig = new Rig()) {
            var radius = Signal.of(0f);
            var card = BoxWidget.create().size(80, 80)
                    .style(s -> s.bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(radius.get())));
            rig.session.mount(RowWidget.create().children(card));
            rig.ui.withAnimation(LINEAR, () -> radius.set(20f));
            rig.session.commit();
            assertEquals(CornerRadii.ZERO, card.presented(StyleKey.CORNER_RADII));
            assertTrue(rig.tracks().isEmpty());
            rig.clock.addAndGet(500_000_000L);
            rig.host.drainPending();
            assertEquals(CornerRadii.all(10), card.presented(StyleKey.CORNER_RADII));
            rig.clock.addAndGet(500_000_000L);
            rig.host.drainPending();
            assertEquals(CornerRadii.all(20), card.presented(StyleKey.CORNER_RADII));
            assertFalse(rig.ui.hasPendingWork());
        }
    }

    /// Structural jobs retain their transaction when the child list is reconciled later.
    @Test void reorderSiblings() {
        try (var rig = new Rig()) {
            var a = BoxWidget.create().size(40, 40).style(s -> s.bg(Color.BLACK))
                    .animateLayout(LayoutAnimationSpec.implicitPosition());
            var b = BoxWidget.create().size(60, 40).animateLayout(LayoutAnimationSpec.implicitPosition());
            var row = RowWidget.create().children(a, b);
            rig.session.mount(row);
            var mount = a.mountId();
            rig.ui.runEventBatch(() -> row.withAnimation(LINEAR, () -> row.children(b, a)));
            rig.session.commit();
            assertEquals(mount, a.mountId());
            assertEquals(2, rig.tracks().size());
            assertEquals(0f, rig.visible(a).x());
            assertEquals(40f, rig.visible(b).x());
            rig.present(1_000_000_000L);
            assertEquals(60f, rig.visible(a).x());
            assertEquals(0f, rig.visible(b).x());
        }
    }

    /// A moving group already carries its children, so only relative changes need a second transform.
    @Test void nestedMotion() {
        try (var rig = new Rig()) {
            var card = BoxWidget.create().size(40, 40).style(s -> s.bg(Color.BLACK));
            var group = RowWidget.create().children(card).animateLayout(SpringSpec.SMOOTH);
            var outer = RowWidget.create().children(BoxWidget.create().size(40, 40), group);
            rig.session.mount(outer);
            outer.gap(120);
            rig.session.commit();
            assertEquals(1, rig.tracks().size());
            assertEquals(40f, rig.visible(card).x());
            rig.present(60_000_000);
            assertEquals(rig.visible(group), rig.visible(card));
            assertTrue(rig.visible(card).x() > 40 && rig.visible(card).x() < 160);
        }
    }

    /// The transaction moves retained children once, then the frame pump owns the whole flight.
    @Test void axisSwap() {
        try (var rig = new Rig()) {
            var clicks = new AtomicInteger();
            var target = Button.of("", clicks::incrementAndGet);
            target.fixedSize(48, 48);
            var row = FlexWidget.create(FlexDirection.ROW).gap(48)
                    .children(BoxWidget.create().size(48, 48), BoxWidget.create().size(48, 48), target);
            row.animateLayout(SpringSpec.SNAPPY);
            rig.session.mount(row);
            assertTrue(rig.tracks().isEmpty());
            var passes = new AtomicInteger();
            rig.ui.setPhaseHook(CommitPhase.LAYOUT_AND_SNAP, passes::incrementAndGet);
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> row.direction(FlexDirection.COLUMN));
            rig.session.commit();
            assertEquals(1, passes.get());
            assertTrue(rig.ui.layoutEngine().lastMeasuredNodes() > 0);
            assertTrue(rig.ui.layoutEngine().lastMeasuredNodes() <= 4);
            assertEquals(2, rig.tracks().size());
            assertEquals(new Rect(192, 0, 48, 48), rig.visible(target));
            var hits = Objects.requireNonNull(rig.ui.lastHitTestSnapshot());
            assertEquals(new Rect(0, 192, 48, 48), Objects.requireNonNull(hits.entry(target, null)).worldBounds());
            rig.present(140_000_000L);
            var moving = rig.visible(target);
            assertTrue(moving.x() > 48 && moving.y() > 48);
            assertEquals(192f, moving.x() + moving.y(), .001);
            assertEquals(1, passes.get());
            rig.click(moving.centerX(), moving.centerY());
            assertEquals(1, clicks.get());
            assertNull(rig.ui.lastFailure());
        }
    }

    /// The second switch occurs between presentations, not at the last presented sample.
    @Test void reverseBetweenFrames() {
        try (var rig = new Rig()) {
            var card = BoxWidget.create().size(48, 48).style(s -> s.bg(Color.BLACK));
            card.animateLayout(LayoutAnimationSpec.implicitPosition());
            var row = FlexWidget.create(FlexDirection.ROW).gap(48).children(BoxWidget.create().size(48, 48), card);
            rig.session.mount(row);
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> row.direction(FlexDirection.COLUMN));
            rig.session.commit();
            var outgoing = assertInstanceOf(MotionTransformTrack.class, rig.tracks().tracks().getFirst());
            rig.present(30_000_000);
            long now = START + 60_000_000;
            rig.clock.set(now);
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> row.direction(FlexDirection.ROW));
            rig.session.commit();
            var incoming = assertInstanceOf(MotionTransformTrack.class, rig.tracks().tracks().getFirst());
            assertEquals(outgoing.slotId(), incoming.slotId());
            assertContinuous(outgoing.translateX(), 0, incoming.translateX(), 96, now);
            assertContinuous(outgoing.translateY(), 96, incoming.translateY(), 0, now);
            rig.present(3_000_000_000L);
            assertEquals(new Rect(96, 0, 48, 48), rig.visible(card));
            rig.assertParked();
            row.direction(FlexDirection.COLUMN);
            rig.session.commit();
            assertTrue(rig.tracks().isEmpty());
            assertEquals(new Rect(0, 96, 48, 48), rig.visible(card));
        }
    }

    /// Measures both coordinates and their derivatives in the enclosing layout space.
    private static void assertContinuous(ScalarMotion before, float oldOrigin,
                                         ScalarMotion after, float newOrigin, long now) {
        assertNotEquals(0, before.velocityAt(now));
        assertEquals(oldOrigin + before.sample(now), newOrigin + after.sample(now), .001f);
        assertEquals(before.velocityAt(now), after.velocityAt(now), .001f);
    }

    /// A card can reveal its new content or scale it, with identical endpoint footprints.
    @Test void expandBounds() {
        for (var mode : List.of(LayoutAnimationMode.BOUNDS_CLIP, LayoutAnimationMode.BOUNDS_SCALE)) {
            try (var rig = new Rig()) {
                var card = BoxWidget.create().size(200, 80).style(s -> s.bg(Color.BLACK));
                card.animateLayout(mode == LayoutAnimationMode.BOUNDS_CLIP
                        ? LayoutAnimationSpec.boundsClip(LINEAR) : LayoutAnimationSpec.boundsScale(LINEAR));
                rig.session.mount(RowWidget.create().children(card));
                card.size(400, 160);
                rig.session.commit();
                assertEquals(new Rect(0, 0, 200, 80), rig.visible(card));
                assertEquals(0, rig.pixel(180, 60));
                assertEquals(255, rig.pixel(210, 60));
                if (mode == LayoutAnimationMode.BOUNDS_CLIP) {
                    assertTrue(rig.tracks().tracks().stream().anyMatch(track -> track instanceof MotionClipTrack));
                    var hits = Objects.requireNonNull(rig.ui.lastHitTestSnapshot());
                    assertEquals(new Rect(0, 0, 400, 160), hits.visualBounds(card, null, rig.ui.visualPose()));
                } else {
                    var transform = assertInstanceOf(MotionTransformTrack.class, rig.tracks().tracks().getFirst());
                    assertEquals(.5f, transform.scaleX().sample(START));
                    assertEquals(.5f, transform.scaleY().sample(START));
                }
                rig.present(500_000_000);
                var mid = rig.visible(card);
                assertTrue(mid.width() > 200 && mid.width() < 400);
                assertTrue(mid.height() > 80 && mid.height() < 160);
                assertEquals(0, rig.pixel((int) mid.maxX() - 5, (int) mid.maxY() - 5));
                assertEquals(255, rig.pixel((int) mid.maxX() + 5, 50));
                rig.present(1_000_000_000);
                assertEquals(new Rect(0, 0, 400, 160), rig.visible(card));
                assertEquals(0, rig.pixel(390, 150));
                rig.assertParked();
            }
        }
    }

    /// Existing tracks are cancelled even when the disabled mutation targets an ancestor.
    @Test void snapExplicitLayout() {
        try (var rig = new Rig()) {
            var card = BoxWidget.create().size(40, 40).style(s -> s.bg(Color.BLACK));
            card.animateLayout(SpringSpec.SNAPPY);
            var row = RowWidget.create().children(BoxWidget.create().size(40, 40), card);
            rig.session.mount(row);
            row.gap(100);
            rig.session.commit();
            assertFalse(rig.tracks().isEmpty());
            rig.present(50_000_000);
            rig.ui.withoutAnimation(() -> row.gap(20));
            rig.session.commit();
            assertEquals(new Rect(60, 0, 40, 40), rig.visible(card));
            assertTrue(rig.tracks().isEmpty());
            rig.ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
            rig.ui.withAnimation(SpringSpec.SNAPPY, () -> {
                row.gap(60);
                card.style(s -> s.opacity(.5f));
            });
            rig.session.commit();
            assertEquals(.5f, card.presented(StyleKey.OPACITY));
            assertEquals(new Rect(100, 0, 40, 40), rig.visible(card));
            assertTrue(rig.tracks().isEmpty());
            rig.assertParked();
        }
    }

    /// An unpublished placement must never become the starting point for a later transition.
    @Test void rejectProjection() {
        try (var rig = new Rig()) {
            var card = BoxWidget.create().size(40, 40);
            card.animateLayout(SpringSpec.SMOOTH);
            var row = RowWidget.create().children(BoxWidget.create().size(40, 40), card);
            rig.session.mount(row);
            rig.ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> { throw new IllegalStateException("Rejected"); });
            row.gap(100);
            assertThrows(IllegalStateException.class, () -> rig.ui.commitFrame(START));
            rig.ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {});
            rig.clock.addAndGet(200_000_000);
            row.gap(160);
            rig.session.commit();
            assertEquals(new Rect(40, 0, 40, 40), rig.visible(card));
            assertFalse(rig.tracks().isEmpty());
        }
    }

    /// A viewport offset changes screen position while the card stays fixed in its document.
    @Test void scrollImmunity() {
        try (var rig = new Rig()) {
            var card = BoxWidget.create().size(100, 40);
            card.animateLayout(SpringSpec.SMOOTH);
            var view = ScrollViewWidget.of(StackWidget.create().children(BoxWidget.create().size(300, 1000),
                    StackWidget.offset(card, 20, 240)));
            rig.session.mount(view);
            assertEquals(new Rect(20, 240, 100, 40), rig.visible(card));
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> view.scrollTo(0, 200));
            rig.session.commit();
            assertEquals(200, view.scrollY());
            assertEquals(new Rect(20, 40, 100, 40), rig.visible(card));
            assertTrue(rig.tracks().isEmpty());
        }
    }

    /// Floating-origin shifts affect both retained rows and freshly generated slots.
    @Test void virtualListImmunity() {
        try (var rig = new Rig()) {
            var source = Signal.of(IntStream.range(0, 1000).boxed().toList());
            var list = VirtualListWidget.of(source, i -> i,
                    (value, index) -> BoxWidget.create().height(40).animateLayout(SpringSpec.SMOOTH), 40);
            rig.session.mount(list);
            var first = list.children().getFirst();
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> list.scrollTo(40));
            rig.session.commit();
            assertTrue(first.isMounted());
            assertEquals(40, list.scrollOffset());
            assertTrue(rig.tracks().isEmpty());
            rig.ui.withAnimation(SpringSpec.SMOOTH, () -> list.scrollTo(20_000));
            rig.session.commit();
            assertFalse(first.isMounted());
            assertEquals(20_000, list.scrollOffset());
            assertTrue(rig.tracks().isEmpty());
            list.scrollTo(0);
            rig.session.commit();
            assertEquals(0, list.scrollOffset());
            assertTrue(rig.tracks().isEmpty());
            assertNull(rig.ui.lastFailure());
        }
    }
}
