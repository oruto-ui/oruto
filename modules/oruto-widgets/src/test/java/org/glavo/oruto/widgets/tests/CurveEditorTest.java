package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.widgets.CurveEditor;
import org.glavo.oruto.widgets.CurveEditorWidget;
import org.glavo.oruto.widgets.CurveKeyframe;
import org.glavo.oruto.widgets.CurveModel;
import org.glavo.oruto.widgets.CurvePreset;
import org.glavo.oruto.widgets.CurveTangentMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit and headless interaction tests for {@link CurveModel}, {@link CurveEditor}, and {@link CurveEditorWidget}.
@NotNullByDefault
final class CurveEditorTest {
    /// Creates a pointer event in logical viewport coordinates.
    private static PointerEvent pointer(UIRuntime ui, int id, PointerAction action,
                                        float x, float y, int button, int buttonsMask, int modifiers, long nanos) {
        return new PointerEvent(id, PointerKind.MOUSE, StylusTool.NONE, action, x, y,
                action == PointerAction.DOWN ? 1f : 0f, 0f, 0f, false, button, buttonsMask, modifiers,
                nanos, ui.surfaceGeneration(), ui.commitVersion());
    }

    /// Creates a keyboard transition event.
    private static KeyEvent key(KeyAction action, PhysicalKey pk, int modifiers, long nanos) {
        return new KeyEvent(action, pk, null, null, false, null, modifiers, nanos);
    }

    /// Maps normalized domain coordinates onto world coordinates inside {@code bounds} using plot inset {@code 14dp}.
    private static float plotX(Rect bounds, float t, float minT, float maxT) {
        float w = bounds.width() - 28f;
        return bounds.x() + 14f + ((t - minT) / (maxT - minT)) * w;
    }

    /// Maps normalized domain value onto world Y inside {@code bounds} using plot inset {@code 14dp}.
    private static float plotY(Rect bounds, float v, float minV, float maxV) {
        float h = bounds.height() - 28f;
        return bounds.maxY() - 14f - ((v - minV) / (maxV - minV)) * h;
    }

    /// Verifies evaluation of all tangent modes and conversion back to {@link CompositionCurve}.
    @Test void curveModelEvaluatesAllTangentModesAndConvertsToCompositionCurve() {
        var linear = CurveModel.linear();
        assertEquals(0.0f, linear.sample(-0.5f), 1e-4f);
        assertEquals(0.5f, linear.sample(0.5f), 1e-4f);
        assertEquals(1.0f, linear.sample(1.5f), 1e-4f);
        assertInstanceOf(CompositionCurve.Linear.class, linear.toCompositionCurve());

        var step = CurveModel.of(List.of(
                CurveKeyframe.constantStep(0f, 0f),
                CurveKeyframe.constantStep(1f, 1f)));
        assertEquals(0f, step.sample(0.0f), 1e-4f);
        assertEquals(0f, step.sample(0.95f), 1e-4f);
        assertEquals(1f, step.sample(1.0f), 1e-4f);
        assertInstanceOf(CompositionCurve.Step.class, step.toCompositionCurve());

        var smooth = CurveModel.of(List.of(
                CurveKeyframe.autoSmooth(0f, 0f),
                CurveKeyframe.autoSmooth(0.5f, 0.8f),
                CurveKeyframe.autoSmooth(1f, 1f)));
        float s25 = smooth.sample(0.25f);
        assertTrue(s25 > 0.25f && s25 < 0.8f, "AUTO_SMOOTH must stay monotone between 0 and 0.8, got " + s25);
        assertNull(smooth.toCompositionCurve(), "3-keyframe curve must not collapse to single CompositionCurve");

        var free = CurveKeyframe.freeBezier(0.5f, 0.5f, 0.15f, 0.25f);
        assertEquals(-0.15f, free.inTangentX(), 1e-6f);
        assertEquals(-0.25f, free.inTangentY(), 1e-6f);
        var updatedFree = free.withOutTangent(0.2f, -0.1f);
        assertEquals(-0.2f, updatedFree.inTangentX(), 1e-6f);
        assertEquals(0.1f, updatedFree.inTangentY(), 1e-6f);

        var broken = CurveKeyframe.brokenBezier(0.5f, 0.5f, -0.1f, 0.2f, 0.3f, -0.1f);
        var updatedBroken = broken.withOutTangent(0.2f, 0.4f);
        assertEquals(-0.1f, updatedBroken.inTangentX(), 1e-6f);
        assertEquals(0.2f, updatedBroken.inTangentY(), 1e-6f);

        // Monotonic clamping enforced by withKeyframe.
        var clamped = smooth.withKeyframe(1, smooth.keyframes().get(1).withTime(2.0f));
        assertTrue(clamped.keyframes().get(1).time() < clamped.keyframes().get(2).time());

        var bezier = CompositionCurve.CubicBezier.EASE_IN_OUT;
        var converted = CurveModel.fromBezier(bezier).toCompositionCurve();
        assertInstanceOf(CompositionCurve.CubicBezier.class, converted);
        var cb = (CompositionCurve.CubicBezier) converted;
        assertEquals(bezier.x1(), cb.x1(), 1e-5f);
        assertEquals(bezier.y1(), cb.y1(), 1e-5f);
        assertEquals(bezier.x2(), cb.x2(), 1e-5f);
        assertEquals(bezier.y2(), cb.y2(), 1e-5f);
    }

    /// Verifies handle clamping (with and without overshoot), atomic commit on release, and preset selection.
    @Test void easingDragClampsHandlesAndFiresAtomicCommit() {
        var signal = Signal.of(new CompositionCurve.CubicBezier(0.25f, 0.25f, 0.75f, 0.75f));
        var commits = new ArrayList<CompositionCurve.CubicBezier>();
        var editor = CurveEditorWidget.easing(signal, signal::set)
                .allowOvershoot(true)
                .presets(CurvePreset.STANDARD_PRESETS)
                .onCommit(commits::add);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320, 320), 1f, Color.WHITE);
            ui.mount(editor);
            ui.commitFrame(0L);
            assertEquals(0, ui.activeTickers(), "Resting curve editor must keep zero active tickers");
            assertEquals(SemanticRole.GROUP, editor.semanticRole());

            Widget canvas = editor.canvasWidget();
            assertNotNull(canvas);
            var bounds = ui.lastHitTestSnapshot().entry(canvas, null).worldBounds();

            // Drag P1 beyond left edge and above top edge (overshoot allowed -> y clamped to 1.35, x to 0).
            float startX = plotX(bounds, 0.25f, 0f, 1f);
            float startY = plotY(bounds, 0.25f, -0.35f, 1.35f);
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.DOWN,
                    startX, startY, 0, 1, 0, 1_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.MOVE,
                    bounds.x() - 40f, bounds.y() - 40f, 0, 1, 0, 2_000_000L));
            assertEquals(0, commits.size(), "onCommit must not fire during live drag");
            assertEquals(0f, signal.peek().x1(), 1e-4f);
            assertEquals(1.35f, signal.peek().y1(), 1e-3f);

            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.UP,
                    bounds.x() - 40f, bounds.y() - 40f, 0, 0, 0, 3_000_000L));
            assertEquals(1, commits.size(), "onCommit must fire exactly once on drag release");

            // Preset selection emits atomic commit.
            var preset = CurvePreset.STANDARD_PRESETS.get(5);
            editor.selectPreset(preset);
            assertEquals(preset.bezier(), signal.peek());
            assertEquals(2, commits.size());
        }
    }

    /// Verifies Shift axis-lock, Ctrl grid-snap, and Right-click/Escape drag rollback without firing onCommit.
    @Test void shiftAxisLockCtrlSnapAndCancelRollbackWork() {
        var initial = new CompositionCurve.CubicBezier(0.25f, 0.25f, 0.75f, 0.75f);
        var signal = Signal.of(initial);
        var commitCount = new AtomicInteger();
        var editor = CurveEditorWidget.easing(signal, signal::set)
                .allowOvershoot(false)
                .gridDivisions(4, 4)
                .onCommit(_ -> commitCount.incrementAndGet());

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320, 320), 1f, Color.WHITE);
            ui.mount(editor);
            ui.commitFrame(0L);
            Widget canvas = editor.canvasWidget();
            assertNotNull(canvas);
            var bounds = ui.lastHitTestSnapshot().entry(canvas, null).worldBounds();

            float startX = plotX(bounds, 0.25f, 0f, 1f);
            float startY = plotY(bounds, 0.25f, 0f, 1f);

            // Horizontal drag with Shift locks Y at initial 0.25.
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.DOWN,
                    startX, startY, 0, 1, 0, 1_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.MOVE,
                    startX + 60f, startY - 12f, 0, 1, KeyEvent.SHIFT, 2_000_000L));
            assertEquals(0.25f, signal.peek().y1(), 1e-4f, "Shift horizontal drag must lock Y axis");
            assertTrue(signal.peek().x1() > 0.35f);

            // Escape cancels and rolls back without firing onCommit.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.ESCAPE, 0, 3_000_000L));
            assertEquals(initial, signal.peek());
            assertEquals(0, commitCount.get());

            // Right-click during drag rolls back cleanly without firing onCommit.
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerAction.DOWN,
                    startX, startY, 0, 1, 0, 4_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerAction.MOVE,
                    plotX(bounds, 0.52f, 0f, 1f), plotY(bounds, 0.77f, 0f, 1f),
                    0, 1, KeyEvent.CTRL, 5_000_000L));
            // Ctrl snaps to 1/4 grid intersections (0.5, 0.75).
            assertEquals(0.5f, signal.peek().x1(), 1e-3f, "Ctrl drag must snap X to grid");
            assertEquals(0.75f, signal.peek().y1(), 1e-3f, "Ctrl drag must snap Y to grid");
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerAction.DOWN,
                    plotX(bounds, 0.52f, 0f, 1f), plotY(bounds, 0.77f, 0f, 1f),
                    2, 3, 0, 6_000_000L));
            assertEquals(initial, signal.peek());
            assertEquals(0, commitCount.get());
        }
    }

    /// Verifies piecewise keyframe insertion, deletion keeping >= 2 keyframes, keyboard nudging, and Tab cycling.
    @Test void piecewiseInsertDeleteAndKeyboardNudgeWork() {
        var signal = Signal.of(CurveModel.linear());
        var commits = new AtomicInteger();
        var editor = CurveEditorWidget.piecewise(signal, signal::set)
                .presets(List.of())
                .showPreviewPlayButton(false)
                .onCommitModel(_ -> commits.incrementAndGet());

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320, 320), 1f, Color.WHITE);
            ui.mount(editor);
            ui.commitFrame(0L);
            Widget canvas = editor.canvasWidget();
            assertNotNull(canvas);
            var bounds = ui.lastHitTestSnapshot().entry(canvas, null).worldBounds();

            // Click directly on linear curve midpoint (0.5, 0.5) to insert a new keyframe.
            float midX = plotX(bounds, 0.5f, 0f, 1f);
            float midY = plotY(bounds, 0.5f, 0f, 1f);
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.DOWN,
                    midX, midY, 0, 1, 0, 1_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.UP,
                    midX, midY, 0, 0, 0, 2_000_000L));
            assertEquals(3, signal.peek().keyframes().size());
            assertEquals(1, editor.selectedIndex());
            assertEquals(1, commits.get());

            // Arrow Up nudges by 0.02; Shift+Arrow Right nudges by 0.005.
            float prevY = signal.peek().keyframes().get(1).value();
            float prevX = signal.peek().keyframes().get(1).time();
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.UP, 0, 3_000_000L));
            assertEquals(prevY + 0.02f, signal.peek().keyframes().get(1).value(), 1e-3f);
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.RIGHT, KeyEvent.SHIFT, 4_000_000L));
            assertEquals(prevX + 0.005f, signal.peek().keyframes().get(1).time(), 1e-3f);

            // Switch tangent mode and verify.
            editor.setSelectedTangentMode(CurveTangentMode.CONSTANT_STEP);
            assertEquals(CurveTangentMode.CONSTANT_STEP, signal.peek().keyframes().get(1).tangentMode());

            // Delete removes interior keyframe, and repeated Delete preserves minimum 2 endpoints.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.DELETE, 0, 5_000_000L));
            assertEquals(2, signal.peek().keyframes().size());
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.DELETE, 0, 6_000_000L));
            assertEquals(2, signal.peek().keyframes().size());

            // Tab cycles between keyframe 0 and keyframe 1.
            assertEquals(0, editor.selectedIndex());
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.TAB, 0, 7_000_000L));
            assertEquals(1, editor.selectedIndex());
        }
    }

    /// Verifies preview animation ticker runs strictly during playback and stops cleanly on completion or reduced motion.
    @Test void previewTickerStopsOnCompletionAndReducedMotion() {
        var editor = CurveEditor.easing(CompositionCurve.CubicBezier.EASE_IN_OUT)
                .showPreviewPlayButton(true)
                .materialize();
        assertInstanceOf(CurveEditorWidget.class, editor);
        var widget = (CurveEditorWidget) editor;

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320, 320), 1f, Color.WHITE);
            ui.mount(widget);
            ui.commitFrame(0L);
            assertEquals(0, ui.activeTickers());
            assertFalse(widget.isPreviewPlaying());

            widget.playPreview();
            assertTrue(widget.isPreviewPlaying());
            assertEquals(1, ui.activeTickers(), "Preview playback must activate exactly one ticker");

            // First tick seeds startNanos; advancing past 800ms stops playback automatically.
            ui.commitFrame(100_000_000L);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(1_000_000_000L);
            assertFalse(widget.isPreviewPlaying());
            assertEquals(0, ui.activeTickers(), "Completed preview must leave zero active tickers");

            // Under Environment.REDUCED_MOTION, preview snaps instantly with zero active tickers.
            ui.updateEnvironment(ui.root().environment().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(1_100_000_000L);
            widget.playPreview();
            assertFalse(widget.isPreviewPlaying());
            assertEquals(0, ui.activeTickers(), "REDUCED motion must keep zero active tickers");
        }
    }
}
