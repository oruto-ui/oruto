package org.glavo.oruto.widgets.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.widgets.ColorPickerWidget;
import org.glavo.oruto.widgets.GradientEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit and headless interaction tests for {@link GradientEditorWidget}.
@NotNullByDefault
final class GradientEditorTest {
    /// Creates a mouse pointer event in logical viewport coordinates.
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

    /// Maps normalized offset {@code [0, 1]} to bar world X using {@code BAR_INSET_X = 9dp}.
    private static float barX(Rect bounds, float offset) {
        return bounds.x() + 9f + offset * (bounds.width() - 18f);
    }

    /// World Y centered on the stop marker rail beneath the 28dp gradient bar.
    private static float markerCenterY(Rect bounds) {
        return bounds.y() + 1f + 28f + 3f + 9f;
    }

    /// Finds the first mounted descendant matching {@code type}.
    private static <T extends Widget> @Nullable T findOfType(@Nullable Widget root, Class<T> type) {
        if (root == null) return null;
        if (type.isInstance(root)) return type.cast(root);
        for (var child : root.children()) {
            var hit = findOfType(child, type);
            if (hit != null) return hit;
        }
        return null;
    }

    /// Verifies dragging a stop past a sibling preserves stable stop identity and commits once on release.
    @Test void draggingStopPastSiblingPreservesActiveIdentity() {
        var initial = List.of(
                new ColorStop(0.2f, Color.argb8(0xffff0000)),
                new ColorStop(0.6f, Color.argb8(0xff0000ff)));
        var stops = Signal.of(initial);
        var commits = new AtomicInteger();
        var editor = GradientEditorWidget.controlled(stops, stops::set)
                .presets(List.of())
                .onCommit(_ -> commits.incrementAndGet());

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(360, 260), 1f, Color.WHITE);
            ui.mount(editor);
            ui.commitFrame(0L);
            assertEquals(SemanticRole.GROUP, editor.semanticRole());
            Widget bar = editor.barWidget();
            assertNotNull(bar);
            var bounds = ui.lastHitTestSnapshot().entry(bar, null).worldBounds();

            long redId = editor.selectedStopId();
            assertEquals(0, editor.selectedStopIndex());
            // Grab red stop at 0.2 and drag it right past blue (0.6) to 0.85.
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.DOWN,
                    barX(bounds, 0.2f), markerCenterY(bounds), 0, 1, 0, 1_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.MOVE,
                    barX(bounds, 0.85f), markerCenterY(bounds), 0, 1, 0, 2_000_000L));
            assertEquals(0, commits.get(), "onCommit must not fire during live drag");
            assertEquals(redId, editor.selectedStopId(), "Dragging past sibling must keep active stop identity");
            assertEquals(1, editor.selectedStopIndex(), "Sorted index should now be 1 while identity stays red");
            assertEquals(0xffff0000, stops.peek().get(1).color().toARGB8());

            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.UP,
                    barX(bounds, 0.85f), markerCenterY(bounds), 0, 0, 0, 3_000_000L));
            assertEquals(1, commits.get());
        }
    }

    /// Verifies click-to-insert color sampling accuracy differs properly between OKLAB and SRGB.
    @Test void clickToInsertSamplesInActiveInterpolationSpace() {
        var initial = List.of(
                new ColorStop(0f, Color.srgb(1f, 0f, 0f)),
                new ColorStop(1f, Color.srgb(0f, 1f, 0f)));
        var srgbEditor = GradientEditorWidget.of(initial).interpolation(GradientInterpolation.SRGB);
        var oklabEditor = GradientEditorWidget.of(initial).interpolation(GradientInterpolation.OKLAB);

        assertTrue(srgbEditor.insertStopAt(0.5f, true));
        assertTrue(oklabEditor.insertStopAt(0.5f, true));
        Color srgbMid = srgbEditor.stops().get(1).color().toSRGB();
        Color oklabMid = oklabEditor.stops().get(1).color().toSRGB();
        // Encoded sRGB midpoint of pure red and pure green is (0.5, 0.5, 0).
        assertEquals(0.5f, srgbMid.c0(), 0.01f);
        assertEquals(0.5f, srgbMid.c1(), 0.01f);
        // OKLab midpoint is perceptually brighter than dark sRGB muddy yellow-brown.
        assertTrue(oklabMid.c0() > srgbMid.c0() + 0.1f || oklabMid.c1() > srgbMid.c1() + 0.1f,
                "Expected perceptual OKLab midpoint to differ clearly from sRGB midpoint");
    }

    /// Verifies tear-off drag past 36dp, Delete removal, and minimum 2-stop preservation.
    @Test void tearOffAndDeletePreserveMinimumTwoStops() {
        var stops = Signal.of(List.of(
                new ColorStop(0f, Color.argb8(0xffef4444)),
                new ColorStop(0.5f, Color.argb8(0xff22c55e)),
                new ColorStop(1f, Color.argb8(0xff3b82f6))));
        var editor = GradientEditorWidget.controlled(stops, stops::set)
                .presets(List.of());

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(360, 260), 1f, Color.WHITE);
            ui.mount(editor);
            ui.commitFrame(0L);
            Widget bar = editor.barWidget();
            assertNotNull(bar);
            var bounds = ui.lastHitTestSnapshot().entry(bar, null).worldBounds();

            // Drag middle stop downward past 36dp threshold to tear it off.
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.DOWN,
                    barX(bounds, 0.5f), markerCenterY(bounds), 0, 1, 0, 1_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.MOVE,
                    barX(bounds, 0.5f), bounds.maxY() + 48f, 0, 1, 0, 2_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.UP,
                    barX(bounds, 0.5f), bounds.maxY() + 48f, 0, 0, 0, 3_000_000L));
            assertEquals(2, stops.peek().size(), "Tear-off past 36dp must remove middle stop");

            // Attempting Delete when only 2 stops remain is a no-op.
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.DELETE, 0, 4_000_000L));
            assertEquals(2, stops.peek().size(), "Editor must always preserve at least 2 stops");
        }
    }

    /// Verifies Right-click/Escape rollback, Reverse, Distribute Evenly, and keyboard controls.
    @Test void rollbackReverseDistributeAndKeyboardShortcutsWork() {
        var initial = List.of(
                new ColorStop(0.1f, Color.argb8(0xff111111)),
                new ColorStop(0.2f, Color.argb8(0xff888888)),
                new ColorStop(0.9f, Color.argb8(0xffeeeeee)));
        var stops = Signal.of(initial);
        var commits = new AtomicInteger();
        var editor = GradientEditorWidget.controlled(stops, stops::set)
                .presets(List.of())
                .onCommit(_ -> commits.incrementAndGet());

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(360, 260), 1f, Color.WHITE);
            ui.mount(editor);
            ui.commitFrame(0L);
            Widget bar = editor.barWidget();
            assertNotNull(bar);
            var bounds = ui.lastHitTestSnapshot().entry(bar, null).worldBounds();

            // Drag then Escape rolls back cleanly with zero commits.
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.DOWN,
                    barX(bounds, 0.1f), markerCenterY(bounds), 0, 1, 0, 1_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 1, PointerAction.MOVE,
                    barX(bounds, 0.45f), markerCenterY(bounds), 0, 1, 0, 2_000_000L));
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.ESCAPE, 0, 3_000_000L));
            assertEquals(0.1f, stops.peek().getFirst().offset(), 1e-4f);
            assertEquals(0, commits.get());

            // Ctrl snap + Right-click cancel rolls back cleanly.
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerAction.DOWN,
                    barX(bounds, 0.1f), markerCenterY(bounds), 0, 1, 0, 600_000_000L));
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerAction.MOVE,
                    barX(bounds, 0.48f), markerCenterY(bounds), 0, 1, KeyEvent.CTRL, 601_000_000L));
            assertEquals(0.5f, stops.peek().get(1).offset(), 1e-3f);
            ui.inputDispatcher().dispatch(pointer(ui, 2, PointerAction.DOWN,
                    barX(bounds, 0.48f), markerCenterY(bounds), 2, 3, 0, 602_000_000L));
            assertEquals(0.1f, stops.peek().getFirst().offset(), 1e-4f);
            assertEquals(0, commits.get());

            // Distribute evenly & Reverse.
            editor.distributeEvenly();
            assertEquals(0.0f, stops.peek().get(0).offset(), 1e-4f);
            assertEquals(0.5f, stops.peek().get(1).offset(), 1e-4f);
            assertEquals(1.0f, stops.peek().get(2).offset(), 1e-4f);

            editor.reverseGradient();
            assertEquals(0xffeeeeee, stops.peek().get(0).color().toARGB8());
            assertEquals(0xff111111, stops.peek().get(2).color().toARGB8());

            // Stable identity keeps #111111 selected after reverse (now at index 2), so LEFT selects index 1.
            assertEquals(2, editor.selectedStopIndex());
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.LEFT, 0, 700_000_000L));
            assertEquals(1, editor.selectedStopIndex());
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.RIGHT, KeyEvent.SHIFT, 701_000_000L));
            assertEquals(0.51f, stops.peek().get(1).offset(), 1e-3f);
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.RIGHT, KeyEvent.CTRL, 702_000_000L));
            assertEquals(0.56f, stops.peek().get(1).offset(), 1e-3f);
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.INSERT, 0, 703_000_000L));
            assertEquals(4, stops.peek().size());
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.DELETE, 0, 704_000_000L));
            assertEquals(3, stops.peek().size());

            // Verify per-stop SLIDER semantic sub-parts exist in published semantic tree.
            var sliders = ui.lastHitTestSnapshot().entries().stream()
                    .filter(e -> e.widget() == bar && e.partId() != null)
                    .toList();
            assertEquals(3, sliders.size());

            // Enter opens anchored ColorPicker popover; closing after edit commits atomically.
            int beforePicker = commits.get();
            ui.inputDispatcher().dispatch(key(KeyAction.DOWN, PhysicalKey.ENTER, 0, 12_000_000L));
            ui.commitFrame(13_000_000L);
            assertTrue(editor.isColorPickerOpen());
            assertNotNull(findOfType(ui.root(), ColorPickerWidget.class));
            editor.closeColorPicker();
            ui.commitFrame(14_000_000L);
            assertFalse(editor.isColorPickerOpen());
            assertEquals(beforePicker, commits.get(), "Closing unchanged picker must not emit spurious commit");
        }
    }
}
