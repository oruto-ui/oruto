package org.glavo.oruto.core.tests;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.dnd.DragActivation;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragPayload;
import org.glavo.oruto.core.dnd.DragStartRequest;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.DirectionalDragGestureRecognizer;
import org.glavo.oruto.core.input.LongPressGestureRecognizer;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ScrollPhase;
import org.glavo.oruto.core.input.ScrollSource;
import org.glavo.oruto.core.input.SerialTapGestureRecognizer;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.input.TapGestureRecognizer;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies reactive `Environment.INTERACTION_HINTS` propagation, lazy gesture/drag wiring,
/// discrete wheel scaling, and solid caret enforcement.
@NotNullByDefault
final class InteractionHintsTest {
    /// Creates an inline mounted runtime using the supplied environment.
    private static UIRuntime mount(BoxWidget root, Environment env) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(100, 100), 1f, Color.WHITE);
        ui.mount(root, env);
        ui.commitFrame(0L);
        return ui;
    }

    /// Dispatches a pointer event at the specified virtual millisecond timestamp.
    private static void pointer(UIRuntime ui, int id, PointerKind kind, PointerAction action,
                                float x, float y, long millis) {
        long nanos = millis * 1_000_000L;
        ui.inputDispatcher().dispatch(new PointerEvent(id, kind, action, x, y, nanos,
                ui.surfaceGeneration(), ui.commitVersion()));
        ui.commitFrame(nanos);
    }

    /// Dispatches a scroll sample with explicit source and precision flags.
    private static void scroll(UIRuntime ui, float dy, ScrollSource source, ScrollPhase phase, boolean precise) {
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                PointerAction.SCROLL, 50, 50, 0, 0, dy, false, 0, 0, 0, 1_000_000L,
                ui.surfaceGeneration(), ui.commitVersion())
                .withScrollMetadata(source, phase, precise, false));
        ui.commitFrame(1_000_000L);
    }

    /// Verifies `SerialTapGestureRecognizer` inherits `doubleClickInterval` lazily while respecting explicit overrides.
    @Test
    void serialTapInheritsHintsAndRespectsExplicitTimeout() {
        var defaultCount = new AtomicInteger();
        var overrideCount = new AtomicInteger();
        var target = BoxWidget.create().size(100, 100);
        target.addGestureRecognizer(SerialTapGestureRecognizer.builder()
                .onDoubleTap(_ -> defaultCount.incrementAndGet()).build());
        target.addGestureRecognizer(SerialTapGestureRecognizer.builder()
                .timeout(Duration.ofMillis(200))
                .onDoubleTap(_ -> overrideCount.incrementAndGet()).build());

        var hints500 = InteractionHints.DEFAULT.withDoubleClickInterval(Duration.ofMillis(500));
        try (var ui = mount(target, Environment.empty().with(Environment.INTERACTION_HINTS, hints500))) {
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 50, 50, 0);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.UP, 50, 50, 10);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 50, 50, 460);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.UP, 50, 50, 470);
            assertEquals(1, defaultCount.get());
            assertEquals(0, overrideCount.get());
        }

        defaultCount.set(0);
        overrideCount.set(0);
        try (var ui = mount(target, Environment.empty().with(Environment.INTERACTION_HINTS, InteractionHints.DEFAULT))) {
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 50, 50, 0);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.UP, 50, 50, 10);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 50, 50, 460);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.UP, 50, 50, 470);
            assertEquals(0, defaultCount.get());
            assertEquals(0, overrideCount.get());
        }
    }

    /// Verifies `TapGestureRecognizer`, `LongPressGestureRecognizer`, and `DirectionalDragGestureRecognizer`
    /// inherit dynamic thresholds from `Environment.INTERACTION_HINTS` without rebuilding recognizers.
    @Test
    void tapLongPressAndDirectionalDragHonorHints() {
        var taps = new AtomicInteger();
        var longPresses = new AtomicInteger();
        var drags = new AtomicInteger();
        var tapBox = BoxWidget.create().size(100, 100);
        tapBox.addGestureRecognizer(TapGestureRecognizer.onTap(_ -> taps.incrementAndGet()));
        var dragBox = BoxWidget.create().size(100, 100);
        dragBox.addGestureRecognizer(DirectionalDragGestureRecognizer.horizontal()
                .onStart(_ -> drags.incrementAndGet()).build());
        var holdBox = BoxWidget.create().size(100, 100);
        holdBox.addGestureRecognizer(LongPressGestureRecognizer.builder()
                .onLongPressStart(_ -> longPresses.incrementAndGet()).build());

        var roomy = InteractionHints.DEFAULT
                .withMouseDragDistanceDp(20f)
                .withLongPressDuration(Duration.ofMillis(250));
        var env = Environment.empty().with(Environment.INTERACTION_HINTS, roomy);

        try (var ui = mount(tapBox, env)) {
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 50, 50, 0);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE, 65, 50, 10);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.UP, 65, 50, 20);
            assertEquals(1, taps.get());
        }
        try (var ui = mount(dragBox, env)) {
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 50, 50, 0);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE, 65, 50, 10);
            assertEquals(0, drags.get());
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE, 75, 50, 20);
            assertEquals(1, drags.get());
        }
        try (var ui = mount(holdBox, env)) {
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 50, 50, 0);
            ui.dispatchDueDeadlines(240_000_000L);
            ui.commitFrame(240_000_000L);
            assertEquals(0, longPresses.get());
            ui.dispatchDueDeadlines(260_000_000L);
            ui.commitFrame(260_000_000L);
            assertEquals(1, longPresses.get());
        }
    }

    /// Verifies `DragManager` reads both default drag distance and hold duration from `Environment.INTERACTION_HINTS`.
    @Test
    void dragManagerHonorsHintsThresholdAndHoldDuration() {
        var key = DragDataKey.<String>of("item");
        var started = new AtomicInteger();
        var dragSource = BoxWidget.create().size(100, 100);
        dragSource.dragSource((_, _) -> {
            started.incrementAndGet();
            return DragStartRequest.move(DragPayload.of(key, "ok"), null);
        }, DragActivation.DRAG);

        var hints = InteractionHints.DEFAULT.withMouseDragDistanceDp(20f)
                .withDragHoldDuration(Duration.ofMillis(200));
        var env = Environment.empty().with(Environment.INTERACTION_HINTS, hints);
        try (var ui = mount(dragSource, env)) {
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 20, 20, 0);
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE, 35, 20, 10);
            assertEquals(0, started.get());
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.MOVE, 45, 20, 20);
            assertEquals(1, started.get());
        }

        started.set(0);
        var holdSource = BoxWidget.create().size(100, 100);
        holdSource.dragSource((_, _) -> {
            started.incrementAndGet();
            return DragStartRequest.move(DragPayload.of(key, "ok"), null);
        }, DragActivation.LONG_PRESS);
        try (var ui = mount(holdSource, env)) {
            pointer(ui, 1, PointerKind.MOUSE, PointerAction.DOWN, 20, 20, 0);
            ui.dispatchDueDeadlines(190_000_000L);
            ui.commitFrame(190_000_000L);
            assertEquals(0, started.get());
            ui.dispatchDueDeadlines(210_000_000L);
            ui.commitFrame(210_000_000L);
            assertEquals(1, started.get());
        }
    }

    /// Verifies discrete `WHEEL` scaling and `WHEEL_SCROLL_PAGE` leave `TRACKPAD` deltas untouched,
    /// and chained scrolling consumes travel in the original raw delta units.
    @Test
    void scrollDriverScalesDiscreteWheelAndPreservesTrackpad() {
        var doubleWheel = Environment.empty()
                .with(Environment.INTERACTION_HINTS, InteractionHints.DEFAULT.withWheelScrollLines(6));
        var viewport = ScrollViewWidget.of(BoxWidget.create().size(100, 500));
        var root = BoxWidget.create().size(100, 100).child(viewport);
        try (var ui = mount(root, doubleWheel)) {
            scroll(ui, 30f, ScrollSource.WHEEL, ScrollPhase.NONE, false);
            assertEquals(60.0, viewport.scrollY(), 1e-6);
            scroll(ui, 15f, ScrollSource.TRACKPAD, ScrollPhase.CHANGED, true);
            assertEquals(75.0, viewport.scrollY(), 1e-6);
        }

        var pageWheel = Environment.empty().with(Environment.INTERACTION_HINTS,
                InteractionHints.DEFAULT.withWheelScrollLines(InteractionHints.WHEEL_SCROLL_PAGE));
        var pageViewport = ScrollViewWidget.of(BoxWidget.create().size(100, 500));
        try (var ui = mount(BoxWidget.create().size(100, 100).child(pageViewport), pageWheel)) {
            scroll(ui, 48f, ScrollSource.WHEEL, ScrollPhase.NONE, false);
            assertEquals(90.0, pageViewport.scrollY(), 1e-6);
            scroll(ui, 12f, ScrollSource.TRACKPAD, ScrollPhase.CHANGED, true);
            assertEquals(102.0, pageViewport.scrollY(), 1e-6);
        }

        // Inner viewport consumes half a scaled wheel step; outer receives the exact remaining half.
        var inner = ScrollViewWidget.of(BoxWidget.create().size(100, 200)).scrollTo(0, 70);
        var outer = ScrollViewWidget.of(ColumnWidget.create().children(
                BoxWidget.create().size(100, 100).child(inner),
                BoxWidget.create().size(100, 300)));
        try (var ui = mount(BoxWidget.create().size(100, 100).child(outer), doubleWheel)) {
            scroll(ui, 30f, ScrollSource.WHEEL, ScrollPhase.NONE, false);
            assertEquals(100.0, inner.scrollY(), 1e-6);
            assertEquals(30.0, outer.scrollY(), 1e-6);
        }
    }

    /// Verifies live `InteractionHintsCapability` updates propagate via `WindowHostSession`
    /// while preserving explicit app-level `Environment.INTERACTION_HINTS` overrides.
    @Test
    void windowHostSessionPropagatesLiveHints() {
        var host = new VirtualOutputHost();
        var root = BoxWidget.create().size(100, 100);
        var updated = InteractionHints.DEFAULT.withDoubleClickInterval(Duration.ofMillis(600));
        var captured = new AtomicReference<InteractionHints>();
        try (var window = host.createWindow(new WindowDescriptor("Hints", new Size(200, 200), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(root);
            assertEquals(InteractionHints.DEFAULT, root.environment().get(Environment.INTERACTION_HINTS));
            host.setInteractionHints(updated);
            host.drainPending();
            captured.set(root.environment().get(Environment.INTERACTION_HINTS));
            assertEquals(updated, captured.get());
        } finally {
            host.close();
        }

        var overrideHost = new VirtualOutputHost();
        var overrideRoot = BoxWidget.create().size(100, 100);
        var appOverride = InteractionHints.DEFAULT.withWheelScrollLines(9);
        try (var window = overrideHost.createWindow(new WindowDescriptor("Override", new Size(200, 200), true, true));
             var session = new WindowHostSession(overrideHost, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(overrideRoot, Environment.empty().with(Environment.INTERACTION_HINTS, appOverride));
            overrideHost.setInteractionHints(updated);
            overrideHost.drainPending();
            assertEquals(appOverride, overrideRoot.environment().get(Environment.INTERACTION_HINTS));
        } finally {
            overrideHost.close();
        }
    }

    /// Verifies `effectiveCaretBlinkInterval()` enforces a solid caret under reduced motion or e-paper.
    @Test
    void effectiveCaretBlinkRespectsReducedMotionAndEPaper() {
        var hints = InteractionHints.DEFAULT.withCaretBlinkInterval(Duration.ofMillis(530));
        var base = Environment.empty().with(Environment.INTERACTION_HINTS, hints);
        assertEquals(Duration.ofMillis(530), base.effectiveCaretBlinkInterval());
        assertEquals(Duration.ZERO, base.with(Environment.REDUCED_MOTION, true).effectiveCaretBlinkInterval());
        assertEquals(Duration.ZERO, base.with(Environment.DISPLAY_MEDIUM, DisplayMedium.E_PAPER).effectiveCaretBlinkInterval());
    }
}
