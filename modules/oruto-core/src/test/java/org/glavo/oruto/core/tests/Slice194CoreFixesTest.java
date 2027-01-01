package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusScopeRole;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.MirroringSurfacePresenter;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.widgets.GridCellAlign;
import org.glavo.oruto.core.widgets.GridPlacement;
import org.glavo.oruto.core.widgets.GridTrack;
import org.glavo.oruto.core.scroll.AnchoredDragState;
import org.glavo.oruto.core.scroll.DraggableAnchors;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticNode;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ClipPathWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.GridWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Regression tests for Slice 194 P0 core runtime, animation, hover/input, and semantics fixes.
@NotNullByDefault
final class Slice194CoreFixesTest {
    /// Creates a baseline test environment with in-memory fonts.
    private static Environment env() {
        return Environment.empty().with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Re-publishing identical font dependencies after suspending a mirror session must re-pin live keys.
    @Test
    void framePumpReleasePinsResetsCachedDependencies() {
        var primaryTracker = new ResourceLifecycleTracker();
        var mirrorTracker = new ResourceLifecycleTracker();
        var viewers = new AtomicBoolean(true);
        var capturedScene = new AtomicReference<@Nullable Scene>();
        var freed = new AtomicInteger();
        var presented = new AtomicInteger();
        // Register the font key used by TextFonts on both trackers.
        var fontKey = new ResourceKey(ResourceKind.FONT, 1L);
        primaryTracker.registerOwned(fontKey, () -> {});
        mirrorTracker.registerOwned(fontKey, freed::incrementAndGet);
        SurfacePresenter primaryPresenter = (surface, scene, pose, damage, id) -> {
            capturedScene.set(scene);
            return true;
        };
        SurfacePresenter mirrorSink = (surface, scene, pose, damage, id) -> {
            presented.incrementAndGet();
            return true;
        };
        var root = ColumnWidget.create().children(TextWidget.of("Pinned text").fonts(TestFonts.chain()));
        try (var host = new VirtualOutputHost();
             var sourceWindow = host.createWindow(new WindowDescriptor("Primary", new Size(120, 80), false, false));
             var destWindow = host.createWindow(new WindowDescriptor("Mirror", new Size(120, 80), false, false));
             var mirroring = new MirroringSurfacePresenter(sourceWindow, primaryPresenter, destWindow, mirrorSink,
                     mirrorTracker, viewers::get);
             var session = new WindowHostSession(host, sourceWindow, new UIRuntime(), mirroring, primaryTracker,
                     RenderThreadingMode.INLINE)) {
            session.mount(root);
            session.commit();
            var scene = capturedScene.get();
            assertNotNull(scene);
            assertFalse(scene.fontDependencies().isEmpty());
            var keys = scene.fontDependencies().stream()
                    .map(id -> new ResourceKey(ResourceKind.FONT, id.value()))
                    .toList();

            // Wait for the initial mirror frame to be presented so the worker holds a lease before suspend.
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (presented.get() < 1 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }

            // Suspend mirror (invokes releasePins) while keeping the exact same scene, and wait until reclaimed.
            viewers.set(false);
            mirroring.requestMirrorRefresh();
            while (freed.get() < keys.size() && System.nanoTime() < deadline) {
                mirrorTracker.collectReclaimable();
                Thread.onSpinWait();
            }
            assertTrue(freed.get() >= keys.size(), "Expected mirror suspend to release scene font pins");
            freed.set(0);

            // Re-register owned keys on the mirror tracker after suspend; resuming with the exact same scene
            // must re-pin them so collectReclaimable() does not reclaim live resources.
            for (var key : keys) {
                mirrorTracker.registerOwned(key, freed::incrementAndGet);
            }
            viewers.set(true);
            mirroring.requestMirrorRefresh();

            assertEquals(0, freed.get(), "Expected resumed mirror publish to re-pin scene font dependencies");
            assertEquals(0, mirrorTracker.collectReclaimable(),
                    "Resumed mirror must keep identical scene font dependencies pinned");
        }
    }

    /// ScrollDriver animation must anchor lazily on first tick instead of teleporting after idle time.
    @Test
    void scrollDriverAnimationDoesNotTeleportAfterIdle() {
        var content = BoxWidget.create().size(100, 1000);
        var scroll = ScrollViewWidget.of(content);
        var container = BoxWidget.create().size(100, 200).child(scroll);
        try (var h = HeadlessTestPlatform.create(new Size(200, 200), 1f, Color.WHITE)) {
            h.mount(container, env());
            h.advanceTime(Duration.ofSeconds(5));
            scroll.animateTo(0, 500, Duration.ofMillis(300));
            h.advanceTime(Duration.ofMillis(16));
            double afterFirstTick = scroll.scrollY();
            assertTrue(afterFirstTick < 250.0,
                    "Expected smooth first tick after 5s idle, but jumped to " + afterFirstTick);
            h.advanceTime(Duration.ofMillis(400));
            assertEquals(500.0, scroll.scrollY(), 1.0);
        }
    }

    /// AnchoredDragState spring must anchor lazily after idle and settle cleanly when animations are disabled mid-flight.
    @Test
    void anchoredDragStateLazyClockAndReducedMotionSettlement() {
        enum Stop { CLOSED, OPEN }
        var state = new AnchoredDragState<>(Stop.CLOSED);
        state.updateAnchors(DraggableAnchors.<Stop>builder()
                .at(Stop.CLOSED, 0f)
                .at(Stop.OPEN, 300f)
                .build());
        var host = BoxWidget.create().size(200, 200).animationsEnabled(true);
        state.attach(host, DirtyDomain.LAYOUT);
        try (var h = HeadlessTestPlatform.create(new Size(200, 200), 1f, Color.WHITE)) {
            h.mount(host, env());
            h.advanceTime(Duration.ofSeconds(5));
            state.animateTo(Stop.OPEN);
            assertTrue(state.isSettling().peek());
            h.advanceTime(Duration.ofMillis(16));
            assertTrue(state.peekOffset() < 150f,
                    "Expected smooth first tick after 5s idle, got " + state.peekOffset());

            // Disable animations mid-settle and verify one final tick snaps to target and clears isSettling().
            host.animationsEnabled(false);
            h.commit();
            h.advanceTime(Duration.ofMillis(16));
            assertEquals(300f, state.peekOffset(), 0.01f);
            assertFalse(state.isSettling().peek(), "isSettling must clear when animations are disabled mid-settle");
            assertEquals(Stop.OPEN, state.peekCurrentValue());
        }
    }

    /// Normal mouse MOVE events must flip InteractionSource.isHovered() for both Control and clickable directives.
    @Test
    void hoverInteractionTracksMouseMoveAndDragOutClearsPressed() {
        var controlSource = MutableInteractionSource.create();
        var button = Button.of("Btn").interactionSource(controlSource);
        var buttonBox = BoxWidget.create().size(80, 40).child(button);
        var directiveSource = MutableInteractionSource.create();
        var clicks = new AtomicInteger();
        var box = BoxWidget.create().size(80, 40).use(WidgetDirectives.clickable(
                directiveSource, null, SemanticRole.BUTTON, "Tap", clicks::incrementAndGet));
        var root = ColumnWidget.create().children(buttonBox, box);
        try (var h = HeadlessTestPlatform.create(new Size(200, 200), 1f, Color.WHITE)) {
            h.mount(root, env());
            var hits = h.runtime().lastHitTestSnapshot();
            assertNotNull(hits);
            long gen = hits.surfaceGeneration();
            long ver = hits.commitVersion();
            var dispatch = h.runtime().inputDispatcher();

            assertFalse(controlSource.isHovered().peek());
            assertFalse(directiveSource.isHovered().peek());

            // Move over button.
            dispatch.dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    20f, 20f, 0f, 0f, 0f, false, 0, 0, 0, 1_000_000L, gen, ver));
            h.commit();
            assertTrue(controlSource.isHovered().peek());
            assertFalse(directiveSource.isHovered().peek());

            // Move onto directive box.
            dispatch.dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    20f, 60f, 0f, 0f, 0f, false, 0, 0, 0, 2_000_000L, gen, ver));
            h.commit();
            assertFalse(controlSource.isHovered().peek());
            assertTrue(directiveSource.isHovered().peek());

            // Press on directive box, drag outside, release — PRESSED and capture must clear without clicking.
            dispatch.dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    20f, 60f, 1f, 0f, 0f, false, 1, 1, 0, 3_000_000L, gen, ver));
            h.commit();
            assertTrue(directiveSource.isPressed().peek());
            assertNotNull(dispatch.capturedTarget(1));

            dispatch.dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.MOVE,
                    180f, 180f, 1f, 0f, 0f, false, 0, 1, 0, 4_000_000L, gen, ver));
            h.commit();
            dispatch.dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.UP,
                    180f, 180f, 0f, 0f, 0f, false, 1, 0, 0, 5_000_000L, gen, ver));
            h.commit();
            assertFalse(directiveSource.isPressed().peek());
            assertFalse((box.pseudoStateMask() & PseudoState.PRESSED.mask()) != 0);
            assertNull(dispatch.capturedTarget(1));
            assertEquals(0, clicks.get());

            // Move out into empty area — hover exits.
            assertFalse(directiveSource.isHovered().peek());
        }
    }

    /// Explicit semantic role overrides must preserve intrinsic text, value, flags, and actions.
    @Test
    void semanticRoleOverridePreservesIntrinsicDefaults() {
        var heading = TextWidget.of("Title");
        heading.semanticRole(SemanticRole.REGION).testTag("heading");
        var search = TextInput.of("query");
        search.semanticRole(SemanticRole.COMBO_BOX).testTag("search");
        var toggleBtn = Button.of("Mute");
        toggleBtn.semanticRole(SemanticRole.SWITCH).testTag("mute");
        var root = ColumnWidget.create().children(heading, search, toggleBtn);
        try (var h = HeadlessTestPlatform.create(new Size(240, 200), 1f, Color.WHITE)) {
            h.mount(root, env());
            SemanticNode headingNode = h.requireByTestTag("heading");
            assertEquals(SemanticRole.REGION, headingNode.role());
            assertEquals("Title", headingNode.name());
            assertEquals("Title", headingNode.value());
            assertTrue((headingNode.flags() & SemanticFlag.READ_ONLY.mask()) != 0);

            SemanticNode searchNode = h.requireByTestTag("search");
            assertEquals(SemanticRole.COMBO_BOX, searchNode.role());
            assertEquals("query", searchNode.value());
            assertTrue(searchNode.actions().contains(SemanticAction.SET_TEXT));

            SemanticNode muteNode = h.requireByTestTag("mute");
            assertEquals(SemanticRole.SWITCH, muteNode.role());
            assertEquals("Mute", muteNode.name());
            assertTrue(muteNode.actions().contains(SemanticAction.CLICK));
        }
    }

    /// ClipPathWidget.clipHitTest() must mark hit geometry dirty so hit snapshots update immediately.
    @Test
    void clipPathWidgetClipHitTestInvalidatesHitSnapshot() {
        var clicks = new AtomicInteger();
        var inner = BoxWidget.create().size(100, 100)
                .use(WidgetDirectives.clickable(clicks::incrementAndGet));
        var clip = ClipPathWidget.of(r -> {
            var b = Path.builder();
            b.moveTo(0, 0);
            b.lineTo(20, 0);
            b.lineTo(20, 20);
            b.lineTo(0, 20);
            b.lineTo(0, 0);
            return b.build();
        }, inner);
        try (var h = HeadlessTestPlatform.create(new Size(120, 120), 1f, Color.WHITE)) {
            h.mount(clip, env());
            h.click(80, 80);
            assertEquals(0, clicks.get(), "Point outside clipped silhouette must miss");

            clip.clipHitTest(false);
            h.commit();
            h.click(80, 80);
            assertEquals(1, clicks.get(), "Disabling clipHitTest must invalidate hit snapshot immediately");
        }
    }

    /// Single-row Auto/MinMax GridWidget rows must stretch default items to final height and keep non-stretched items natural.
    @Test
    void gridWidgetAutoAndMinMaxRowAlignment() {
        var stretched = BoxWidget.create().size(40, 20);
        var tall = BoxWidget.create().size(40, 80);
        var startAligned = BoxWidget.create().size(40, 20);
        var grid = GridWidget.create()
                .columns(GridTrack.px(60), GridTrack.px(60), GridTrack.px(60))
                .rows(new GridTrack.MinMax(50, 200))
                .child(stretched, GridPlacement.at(0, 0))
                .child(tall, GridPlacement.at(1, 0))
                .child(startAligned, new GridPlacement(2, 0, 1, 1, null, GridCellAlign.START));
        try (var h = HeadlessTestPlatform.create(new Size(240, 200), 1f, Color.WHITE)) {
            h.mount(grid, env());
            assertEquals(80f, stretched.layoutGeometry().logicalBounds().height(), 0.5f);
            assertEquals(80f, tall.layoutGeometry().logicalBounds().height(), 0.5f);
            assertEquals(20f, startAligned.layoutGeometry().logicalBounds().height(), 0.5f);
        }
    }

    /// Synthetic navigation key delivery must visit AT_TARGET phase before invoking Control.handleKey().
    @Test
    void syntheticKeyVisitsAtTargetPhase() {
        var phases = new AtomicInteger();
        var button = Button.of("Go");
        button.onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.phase() == EventPhase.AT_TARGET) phases.incrementAndGet();
        });
        try (var h = HeadlessTestPlatform.create(new Size(120, 80), 1f, Color.WHITE)) {
            h.mount(button, env());
            assertTrue(h.runtime().focusManager().requestFocus(new FocusTarget(button), FocusOrigin.KEYBOARD, true));
            h.sendNavigation(UINavigationAction.CONFIRM);
            assertTrue(phases.get() >= 1, "Expected AT_TARGET phase to be visited for synthetic key");
        }
    }

    /// suspendWindowFocus() must preserve lastPrimaryFocus across window deactivation.
    @Test
    void focusManagerSuspendPreservesLastPrimaryFocus() {
        var primary = BoxWidget.create().size(60, 40).focusable(true);
        primary.focusScope(primary.focusScope().withRole(FocusScopeRole.PRIMARY));
        try (var h = HeadlessTestPlatform.create(new Size(120, 80), 1f, Color.WHITE)) {
            h.mount(primary, env());
            var fm = h.runtime().focusManager();
            assertTrue(fm.requestFocus(new FocusTarget(primary), FocusOrigin.KEYBOARD, true));
            assertEquals(new FocusTarget(primary), fm.lastPrimaryFocus());
            fm.suspendWindowFocus();
            assertNull(fm.currentFocus());
            assertEquals(new FocusTarget(primary), fm.lastPrimaryFocus(),
                    "suspendWindowFocus must retain lastPrimaryFocus for auxiliary restoration");
            assertTrue(fm.restoreWindowFocus());
            assertEquals(new FocusTarget(primary), fm.currentFocus());
        }
    }

    /// CLOSED lifecycle callback must return immediately after closing without touching the closed pump.
    @Test
    void windowHostSessionClosedLifecycleDoesNotTouchClosedPump() {
        SurfacePresenter presenter = (surface, scene, pose, damage, id) -> true;
        try (var host = new VirtualOutputHost();
             var session = new WindowHostSession(host, host.createWindow(
                     new WindowDescriptor("CloseTest", new Size(80, 60), false, false)), new UIRuntime(),
                     presenter, new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(BoxWidget.create());
            assertDoesNotThrow(() -> session.onLifecycleChanged(SurfaceLifecycleState.CLOSED));
        }
    }
}
