package org.glavo.oruto.widgets.tests;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.adorner.AdornerHostWidget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.LogicalKey;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.FormFieldWidget;
import org.glavo.oruto.widgets.SelectionHandlesAdorner;
import org.glavo.oruto.widgets.SelectionHandlesAdorner.HandleEdge;
import org.glavo.oruto.widgets.SelectionHandlesAdorner.ResizeDelta;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@code ValidationAdorner}, {@link FormFieldWidget#adornerErrors(boolean)},
/// and {@link SelectionHandlesAdorner}.
@NotNullByDefault
final class AdornerWidgetsTest {
    /// Toggling validation errors with adornerErrors(true) triggers zero layout invalidations.
    @Test void validationAdornerTogglesWithoutLayoutInvalidation() {
        var error = Signal.<@Nullable String>of(null);
        var field = FormFieldWidget.of("Name", TextInput.create())
                .error(error)
                .adornerErrors(true);
        assertTrue(field.usesAdornerErrors());

        try (var host = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, Color.WHITE)) {
            host.mount(field);
            var ui = host.runtime();
            var initialBounds = Objects.requireNonNull(field.layoutGeometry()).logicalBounds();

            error.set("Required");
            host.commit();
            assertEquals(0, ui.lastCommitMetrics().layoutMeasuredNodes());
            assertEquals(initialBounds, Objects.requireNonNull(field.layoutGeometry()).logicalBounds());
            assertTrue(ui.adorners().hasActivePaintAdorners());

            error.set(null);
            host.commit();
            assertEquals(0, ui.lastCommitMetrics().layoutMeasuredNodes());
            assertEquals(initialBounds, Objects.requireNonNull(field.layoutGeometry()).logicalBounds());
        }
    }

    /// SelectionHandlesAdorner places 8 interactive Thumb handles, reports edge deltas, and cancels on Escape.
    @Test void selectionHandlesDragAndCancelOnEscape() {
        var deltas = new ArrayList<ResizeDelta>();
        var target = BoxWidget.create().size(100f, 60f);
        var hostWidget = AdornerHostWidget.of(BoxWidget.create().size(240f, 160f)
                .style(s -> s.paddingInline(40f).paddingBlock(30f))
                .child(target));

        try (var host = HeadlessTestPlatform.create(new Size(240f, 160f), 1f, Color.WHITE)) {
            host.mount(hostWidget);
            host.commit();
            var ui = host.runtime();
            try (var _ = SelectionHandlesAdorner.attach(hostWidget, target, deltas::add)) {
                host.commit();
                var targetBounds = Objects.requireNonNull(ui.lastHitTestSnapshot().entry(target, null)).worldBounds();
                // Drag SE corner handle right by +24px and down by +12px.
                float sx = targetBounds.maxX();
                float sy = targetBounds.maxY();
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                        sx, sy, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                        sx + 24f, sy + 12f, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
                assertEquals(1, deltas.size());
                assertEquals(HandleEdge.SE, deltas.getFirst().edge());
                assertEquals(24f, deltas.getFirst().deltaX(), 0.1f);
                assertEquals(12f, deltas.getFirst().deltaY(), 0.1f);
                assertFalse(deltas.getFirst().cancelled());

                // Pressing Escape cancels with cancelled == true and accumulated totalDelta for rollback.
                assertTrue(ui.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.ESCAPE,
                        LogicalKey.named(PhysicalKey.ESCAPE), null, false, null, 0, 3_000_000L)));
                assertEquals(2, deltas.size());
                assertEquals(HandleEdge.SE, deltas.get(1).edge());
                assertTrue(deltas.get(1).cancelled());
                assertEquals(24f, deltas.get(1).totalDeltaX(), 0.1f);
                assertEquals(12f, deltas.get(1).totalDeltaY(), 0.1f);
            }
        }
    }
}
