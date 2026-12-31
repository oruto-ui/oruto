package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragEffect;
import org.glavo.oruto.core.dnd.DragEvent;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragPreview;
import org.glavo.oruto.core.dnd.DragResult;
import org.glavo.oruto.core.dnd.DragSourceHandler;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.dnd.WidgetDropHandler;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.scene.composition.*;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Headless lifecycle tests for the in-app typed drag and drop engine in {@code org.glavo.oruto.core.dnd}.
@NotNullByDefault
final class DragAndDropTest {
    /// Typed key used across DnD tests.
    private static final DragDataKey<String> ITEM_KEY = DragDataKey.of("item");
    /// Secondary incompatible key for filtering tests.
    private static final DragDataKey<Integer> NUMBER_KEY = DragDataKey.of("number");

    /// Creates a configured single-writer runtime.
    private static UIRuntime runtime() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(400, 300), 1f, Color.WHITE);
        return ui;
    }

    /// Sends a mouse pointer event against the latest committed snapshot.
    private static void pointer(UIRuntime ui, PointerAction action, float x, float y, int modifiers) {
        int button = action == PointerAction.DOWN || action == PointerAction.UP ? 1 : 0;
        int buttons = action == PointerAction.DOWN || action == PointerAction.MOVE ? 1 : 0;
        var event = new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, buttons, 0f, 0f, false, button, buttons, modifiers,
                0L, ui.surfaceGeneration(), ui.commitVersion());
        ui.inputDispatcher().dispatch(event);
    }

    /// Sends a mouse pointer event without keyboard modifiers.
    private static void pointer(UIRuntime ui, PointerAction action, float x, float y) {
        pointer(ui, action, x, y, 0);
    }

    /// Returns the committed world center of a widget.
    private static Point center(UIRuntime ui, Widget widget) {
        Rect b = requireNonNull(requireNonNull(ui.lastHitTestSnapshot()).entry(widget, null)).worldBounds();
        return new Point(b.centerX(), b.centerY());
    }

    /// Drop discovery and coordinates use the same translated and scaled target.
    @Test void transformedTarget() {
        try (var ui = runtime()) {
            var dropped = new AtomicReference<@Nullable DragEvent>();
            var source = BoxWidget.create().fixedSize(80, 40);
            source.dragSource((widget, down) -> DragStartRequest.move(
                    DragPayload.of(ITEM_KEY, "A"), DragPreview.label("A")));
            var target = BoxWidget.create().fixedSize(120, 60);
            target.dropTarget(new WidgetDropHandler() {
                /// Accepts only the test payload.
                @Override public boolean canAccept(DragPayload payload) { return payload.contains(ITEM_KEY); }
                /// Allows dropping anywhere in the transformed box.
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                /// Retains the coordinates for verification.
                @Override public DragEffect onDrop(DragEvent event) {
                    dropped.set(event);
                    return DragEffect.MOVE;
                }
            });
            var tx = new ScalarMotion.Tween(0, 320, 0, 100, new CompositionCurve.Linear(), CompositionRepeat.ONCE);
            target.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                    tx, new ScalarMotion.Constant(0)).withPivot(80, 0)
                    .withScale(new ScalarMotion.Constant(.5f), new ScalarMotion.Constant(1)));
            ui.mount(RowWidget.create().children(source, target));
            ui.commitFrame(0);
            var pose = EvaluatedPose.sample(requireNonNull(ui.lastScene()).compositionTracks(), 50);
            ui.setVisualPoseSupplier(() -> pose);
            pointer(ui, PointerAction.DOWN, 10, 10);
            pointer(ui, PointerAction.MOVE, 260, 20);
            pointer(ui, PointerAction.UP, 260, 20);
            var event = requireNonNull(dropped.get());
            assertEquals(260, event.windowX());
            assertEquals(40, event.localX());
            assertEquals(20, event.localY());
            assertEquals(new Rect(240, 0, 60, 60), event.targetBounds());
        }
    }

    /// Sub-threshold press/move/release fires normal click without starting a drag.
    @Test void thresholdPreventsAccidentalDrag() {
        try (var ui = runtime()) {
            var clicked = new AtomicInteger();
            var started = new AtomicBoolean();
            var source = BoxWidget.create().fixedSize(80, 40);
            source.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.UP) clicked.incrementAndGet();
            });
            source.dragSource(new DragSourceHandler() {
                @Override
                public DragStartRequest onDragStart(Widget s, PointerEvent startEvent) {
                    started.set(true);
                    return DragStartRequest.move(DragPayload.of(ITEM_KEY, "A"), DragPreview.label("A"));
                }
            });
            ui.mount(RowWidget.create().children(source));
            ui.commitFrame(0);

            var p = center(ui, source);
            pointer(ui, PointerAction.DOWN, p.x(), p.y());
            pointer(ui, PointerAction.MOVE, p.x() + 3f, p.y() + 2f);
            assertFalse(ui.dragManager().isDragging().peek());
            pointer(ui, PointerAction.UP, p.x() + 3f, p.y() + 2f);
            assertFalse(started.get());
            assertEquals(1, clicked.get());
        }
    }

    /// Verifies complete move/copy lifecycle including modifier-aware effect negotiation.
    @Test void fullMoveAndCopyLifecycle() {
        try (var ui = runtime()) {
            var events = new ArrayList<String>();
            var dropped = new AtomicReference<@Nullable String>();
            var result = new AtomicReference<@Nullable DragResult>();

            var source = BoxWidget.create().fixedSize(80, 60);
            source.dragSource(new DragSourceHandler() {
                @Override
                public DragStartRequest onDragStart(Widget s, PointerEvent startEvent) {
                    events.add("start");
                    return DragStartRequest.of(DragPayload.of(ITEM_KEY, "card-1"),
                            EnumSet.of(DragEffect.MOVE, DragEffect.COPY),
                            DragPreview.label("Card 1"));
                }

                @Override
                public void onDragEnd(Widget s, DragResult res) {
                    events.add("end");
                    result.set(res);
                }
            });

            var target = BoxWidget.create().fixedSize(120, 60);
            target.dropTarget(new WidgetDropHandler() {
                @Override
                public boolean canAccept(DragPayload payload) {
                    return payload.contains(ITEM_KEY);
                }

                @Override
                public DragEffect onDragEnter(DragEvent event) {
                    events.add("enter");
                    return event.preferredEffect();
                }

                @Override
                public DragEffect onDragOver(DragEvent event) {
                    events.add("over:" + event.preferredEffect());
                    return event.preferredEffect();
                }

                @Override
                public DragEffect onDrop(DragEvent event) {
                    events.add("drop:" + event.preferredEffect());
                    dropped.set(event.payload().get(ITEM_KEY));
                    return event.preferredEffect();
                }
            });

            ui.mount(RowWidget.create().gap(16).children(source, target));
            ui.commitFrame(0);

            var s = center(ui, source);
            var t = center(ui, target);
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, s.x() + 12f, s.y());
            assertTrue(ui.dragManager().isDragging().peek());
            assertNotNull(ui.dragManager().overlayPainter());
            ui.commitFrame(16_000_000L);
            assertNotNull(ui.lastScene());

            pointer(ui, PointerAction.MOVE, t.x(), t.y(), KeyEvent.CTRL);
            assertEquals(DragEffect.COPY, ui.dragManager().activeEffect());
            pointer(ui, PointerAction.UP, t.x(), t.y(), KeyEvent.CTRL);

            assertFalse(ui.dragManager().isDragging().peek());
            assertNull(ui.dragManager().overlayPainter());
            assertEquals("card-1", dropped.get());
            assertEquals(new DragResult(true, DragEffect.COPY), result.get());
            assertEquals(List.of("start", "enter", "over:COPY", "drop:COPY", "end"), events);
        }
    }

    /// Inner target rejecting a payload key transparently falls through to an enclosing accepting ancestor.
    @Test void incompatibleInnerTargetFallsThroughToOuter() {
        try (var ui = runtime()) {
            var droppedOnOuter = new AtomicBoolean();
            var source = BoxWidget.create().fixedSize(60, 60);
            source.dragSource((s, e) -> DragStartRequest.move(DragPayload.of(ITEM_KEY, "X"), null));

            var inner = BoxWidget.create().fixedSize(100, 60);
            inner.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return payload.contains(NUMBER_KEY); }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public DragEffect onDrop(DragEvent event) { fail("Inner should not receive ITEM_KEY"); return DragEffect.NONE; }
            });
            var outer = BoxWidget.create().child(inner);
            outer.fixedSize(120, 80);
            outer.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return payload.contains(ITEM_KEY); }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public DragEffect onDrop(DragEvent event) { droppedOnOuter.set(true); return DragEffect.MOVE; }
            });

            ui.mount(RowWidget.create().gap(10).children(source, outer));
            ui.commitFrame(0);

            var s = center(ui, source);
            var i = center(ui, inner);
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, i.x(), i.y());
            assertSame(outer, ui.dragManager().activeTarget());
            pointer(ui, PointerAction.UP, i.x(), i.y());
            assertTrue(droppedOnOuter.get());
        }
    }

    /// Moving from target A to target B delivers onDragLeave(A) before onDragEnter(B).
    @Test void targetSwitchingOrdersLeaveBeforeEnter() {
        try (var ui = runtime()) {
            var log = new ArrayList<String>();
            var source = BoxWidget.create().fixedSize(60, 60);
            source.dragSource((s, e) -> DragStartRequest.move(DragPayload.of(ITEM_KEY, "item"), null));

            var a = BoxWidget.create().fixedSize(80, 60);
            a.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return true; }
                @Override public DragEffect onDragEnter(DragEvent event) { log.add("enterA"); return DragEffect.MOVE; }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public void onDragLeave(DragPayload payload, Widget src) { log.add("leaveA"); }
                @Override public DragEffect onDrop(DragEvent event) { log.add("dropA"); return DragEffect.MOVE; }
            });
            var b = BoxWidget.create().fixedSize(80, 60);
            b.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return true; }
                @Override public DragEffect onDragEnter(DragEvent event) { log.add("enterB"); return DragEffect.MOVE; }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public void onDragLeave(DragPayload payload, Widget src) { log.add("leaveB"); }
                @Override public DragEffect onDrop(DragEvent event) { log.add("dropB"); return DragEffect.MOVE; }
            });

            ui.mount(RowWidget.create().gap(10).children(source, a, b));
            ui.commitFrame(0);

            var s = center(ui, source);
            var pa = center(ui, a);
            var pb = center(ui, b);
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, pa.x(), pa.y());
            pointer(ui, PointerAction.MOVE, pb.x(), pb.y());
            pointer(ui, PointerAction.UP, pb.x(), pb.y());

            assertEquals(List.of("enterA", "leaveA", "enterB", "dropB"), log);
        }
    }

    /// Dropping on empty space or a rejecting target ends with REJECTED.
    @Test void rejectionOnEmptySpaceOrDecliningTarget() {
        try (var ui = runtime()) {
            var end = new AtomicReference<@Nullable DragResult>();
            var source = BoxWidget.create().fixedSize(60, 60);
            source.dragSource(new DragSourceHandler() {
                @Override
                public DragStartRequest onDragStart(Widget s, PointerEvent startEvent) {
                    return DragStartRequest.move(DragPayload.of(ITEM_KEY, "X"), null);
                }

                @Override
                public void onDragEnd(Widget s, DragResult res) {
                    end.set(res);
                }
            });
            var decline = BoxWidget.create().fixedSize(80, 60);
            decline.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return true; }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.NONE; }
                @Override public DragEffect onDrop(DragEvent event) { return DragEffect.NONE; }
            });

            ui.mount(RowWidget.create().gap(10).children(source, decline));
            ui.commitFrame(0);

            var s = center(ui, source);
            var d = center(ui, decline);
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, d.x(), d.y());
            assertEquals(DragEffect.NONE, ui.dragManager().activeEffect());
            pointer(ui, PointerAction.UP, d.x(), d.y());
            assertEquals(DragResult.REJECTED, end.get());
        }
    }

    /// Escape and POINTER_CANCEL both notify target leave and source cancellation.
    @Test void escapeAndPointerCancelAbortDrag() {
        try (var ui = runtime()) {
            var left = new AtomicInteger();
            var ends = new ArrayList<DragResult>();
            var source = BoxWidget.create().fixedSize(60, 60);
            source.dragSource(new DragSourceHandler() {
                @Override
                public DragStartRequest onDragStart(Widget s, PointerEvent startEvent) {
                    return DragStartRequest.move(DragPayload.of(ITEM_KEY, "X"), null);
                }

                @Override
                public void onDragEnd(Widget s, DragResult res) {
                    ends.add(res);
                }
            });
            var target = BoxWidget.create().fixedSize(80, 60);
            target.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return true; }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public void onDragLeave(DragPayload payload, Widget src) { left.incrementAndGet(); }
                @Override public DragEffect onDrop(DragEvent event) { return DragEffect.MOVE; }
            });

            ui.mount(RowWidget.create().gap(10).children(source, target));
            ui.commitFrame(0);

            var s = center(ui, source);
            var t = center(ui, target);

            // Cancel via Escape
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, t.x(), t.y());
            assertTrue(ui.inputDispatcher().dispatchConsumed(new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE, null, null, false, null, 0, 0L)));
            assertFalse(ui.dragManager().isDragging().peek());
            assertEquals(1, left.get());
            assertEquals(DragResult.CANCELLED, ends.getLast());

            // Cancel via POINTER_CANCEL
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, t.x(), t.y());
            pointer(ui, PointerAction.CANCEL, t.x(), t.y());
            assertFalse(ui.dragManager().isDragging().peek());
            assertEquals(2, left.get());
            assertEquals(DragResult.CANCELLED, ends.getLast());
        }
    }

    /// An open modal barrier blocks dragging onto drop targets behind the modal.
    @Test void modalBarrierBlocksBackgroundDropTarget() {
        try (var ui = runtime()) {
            var source = BoxWidget.create().fixedSize(60, 60);
            source.dragSource((s, e) -> DragStartRequest.move(DragPayload.of(ITEM_KEY, "X"), null));

            var behind = BoxWidget.create().fixedSize(120, 120);
            behind.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return true; }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public DragEffect onDrop(DragEvent event) { return DragEffect.MOVE; }
            });
            var barrier = BoxWidget.create().fixedSize(400, 300).hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            var showModal = Signal.ofBoolean(false);
            var modal = SwitchWidget.of(Signal.computed(showModal::get), open -> open ? barrier : BoxWidget.create());

            ui.mount(StackWidget.create().children(RowWidget.create().gap(10).children(source, behind), modal));
            ui.commitFrame(0);

            var s = center(ui, source);
            var b = center(ui, behind);
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, b.x(), b.y());
            assertSame(behind, ui.dragManager().activeTarget());

            showModal.set(true);
            ui.commitFrame(16_000_000L);
            pointer(ui, PointerAction.MOVE, b.x(), b.y());
            assertNull(ui.dragManager().activeTarget());
            assertEquals(DragEffect.NONE, ui.dragManager().activeEffect());
        }
    }

    /// Unmounting the active drag source or active drop target mid-drag cleans up safely.
    @Test void unmountSourceOrTargetMidDragIsSafe() {
        try (var ui = runtime()) {
            var showSource = Signal.ofBoolean(true);
            var showTarget = Signal.ofBoolean(true);
            var ended = new AtomicReference<@Nullable DragResult>();

            var source = BoxWidget.create().fixedSize(60, 60);
            source.dragSource(new DragSourceHandler() {
                @Override
                public DragStartRequest onDragStart(Widget s, PointerEvent startEvent) {
                    return DragStartRequest.move(DragPayload.of(ITEM_KEY, "X"), null);
                }

                @Override
                public void onDragEnd(Widget s, DragResult res) {
                    ended.set(res);
                }
            });
            var target = BoxWidget.create().fixedSize(80, 60);
            target.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return true; }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public void onDragLeave(DragPayload payload, Widget src) { fail("Must not call leave on unmounting target"); }
                @Override public DragEffect onDrop(DragEvent event) { return DragEffect.MOVE; }
            });

            ui.mount(RowWidget.create().gap(10).children(
                    SwitchWidget.of(Signal.computed(showSource::get), s -> s ? source : BoxWidget.create().fixedSize(60, 60)),
                    SwitchWidget.of(Signal.computed(showTarget::get), t -> t ? target : BoxWidget.create().fixedSize(80, 60))));
            ui.commitFrame(0);

            var s = center(ui, source);
            var t = center(ui, target);
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, t.x(), t.y());
            assertSame(target, ui.dragManager().activeTarget());

            // Unmount active target mid-drag
            showTarget.set(false);
            ui.commitFrame(16_000_000L);
            assertNull(ui.dragManager().activeTarget());
            assertTrue(ui.dragManager().isDragging().peek());

            // Unmount active source mid-drag
            showSource.set(false);
            ui.commitFrame(32_000_000L);
            assertFalse(ui.dragManager().isDragging().peek());
            assertEquals(DragResult.CANCELLED, ended.get());
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Dragging near the bottom edge of a ScrollView scrolls automatically and removes its ticker on release.
    @Test void autoScrollAdvancesAndReleasesTicker() {
        try (var ui = runtime()) {
            var source = BoxWidget.create().fixedSize(60, 40);
            source.dragSource((s, e) -> DragStartRequest.move(DragPayload.of(ITEM_KEY, "X"), null));

            var tall = BoxWidget.create().fixedSize(200, 600);
            tall.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return true; }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public DragEffect onDrop(DragEvent event) { return DragEffect.MOVE; }
            });
            var scroll = ScrollViewWidget.of(tall).fitWidth(true);
            scroll.fixedSize(200, 120);

            ui.mount(ColumnWidget.create().gap(8).children(source, scroll));
            ui.commitFrame(0);

            var s = center(ui, source);
            Rect sb = requireNonNull(requireNonNull(ui.lastHitTestSnapshot()).entry(scroll, null)).worldBounds();
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            // Hover 4 dp from the bottom edge of the ScrollView.
            pointer(ui, PointerAction.MOVE, sb.centerX(), sb.y() + sb.height() - 4f);
            assertEquals(1, ui.activeTickers());

            ui.commitFrame(100_000_000L);
            ui.commitFrame(140_000_000L);
            assertTrue(scroll.scrollY() > 0d, "Expected ScrollView to auto-scroll downward");

            // Move to center (out of hot-zone) -> ticker immediately detaches.
            pointer(ui, PointerAction.MOVE, sb.centerX(), sb.centerY());
            assertEquals(0, ui.activeTickers());

            // Re-enter edge zone then drop -> ticker immediately detaches.
            pointer(ui, PointerAction.MOVE, sb.centerX(), sb.y() + sb.height() - 4f);
            assertEquals(1, ui.activeTickers());
            pointer(ui, PointerAction.UP, sb.centerX(), sb.y() + sb.height() - 4f);
            assertEquals(0, ui.activeTickers());
        }
    }

    /// A translucent overlay above a drop target does not block drag discovery underneath.
    @Test void findsDropTargetBehindTranslucentLayer() {
        try (var ui = runtime()) {
            var dropped = new AtomicBoolean();
            var source = BoxWidget.create().fixedSize(60, 60);
            source.dragSource((s, e) -> DragStartRequest.move(DragPayload.of(ITEM_KEY, "X"), null));

            var target = BoxWidget.create().fixedSize(120, 120);
            target.dropTarget(new WidgetDropHandler() {
                @Override public boolean canAccept(DragPayload payload) { return payload.contains(ITEM_KEY); }
                @Override public DragEffect onDragOver(DragEvent event) { return DragEffect.MOVE; }
                @Override public DragEffect onDrop(DragEvent event) { dropped.set(true); return DragEffect.MOVE; }
            });
            var cover = BoxWidget.create().fixedSize(120, 120).hitTestPolicy(HitTestPolicy.TRANSLUCENT);
            ui.mount(RowWidget.create().gap(10).children(source, StackWidget.create().children(target, cover)));
            ui.commitFrame(0);

            var s = center(ui, source);
            var t = center(ui, target);
            pointer(ui, PointerAction.DOWN, s.x(), s.y());
            pointer(ui, PointerAction.MOVE, t.x(), t.y());
            assertSame(target, ui.dragManager().activeTarget());
            pointer(ui, PointerAction.UP, t.x(), t.y());
            assertTrue(dropped.get());
        }
    }
}
