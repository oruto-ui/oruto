package org.glavo.oruto.widgets.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.DialogWidget;
import org.glavo.oruto.widgets.collection.*;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Modal entry and gamepad traversal across small realized windows.
@NotNullByDefault
final class DialogAndVirtualFocusTest {
    /// Restores both the triggering widget and its original ring.
    @Test void dialog() {
        var field = TextInput.of("edit");
        field.focusScope(FocusScopeConfig.autoFocusScope());
        var dialog = DialogWidget.of("Edit", field);
        var trigger = Button.of("Open");
        try (var host = HeadlessTestPlatform.create(new Size(640, 360), 1, Color.WHITE)) {
            host.mount(StackWidget.create().children(trigger, dialog));
            var focus = host.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(trigger), FocusOrigin.GAMEPAD));
            host.runtime().runEventBatch(dialog::open);
            host.commit();
            assertSame(field, Objects.requireNonNull(focus.currentFocus()).widget());
            host.runtime().runEventBatch(dialog::close);
            host.commit();
            assertSame(trigger, Objects.requireNonNull(focus.currentFocus()).widget());
            assertEquals(FocusOrigin.GAMEPAD, focus.currentFocusOrigin());
            assertTrue(focus.isFocusVisible());
        }
    }

    /// Both collection types cross several realization boundaries.
    @Test void traversal() {
        var data = Signal.of(IntStream.range(0, 200).boxed().toList());
        var cells = new HashMap<Integer, Button>();
        var column = new TableColumn<Integer>("id", "ID", 100, 50, 140, true, null,
                (item, index) -> {
                    var button = Button.of("Row");
                    cells.put(item.peek(), button);
                    return button;
                });
        var table = new VirtualTableWidget<>(data, i -> i, List.of(column));
        var grid = new VirtualGridWidget<>(data, i -> i, (item, index) -> Button.of("Cell"), 100, 50,
                0, 0, 0, 0, 32, new SelectionModel<>(SelectionMode.SINGLE));
        for (boolean useGrid : new boolean[] {false, true}) {
            try (var host = HeadlessTestPlatform.create(new Size(300, 150), 1, Color.WHITE)) {
                host.mount(useGrid ? grid : table);
                var focus = host.runtime().focusManager();
                var first = useGrid ? Objects.requireNonNull(grid.realizedItem(0)).children().getFirst() : cells.get(0);
                assertTrue(focus.requestFocus(new FocusTarget(Objects.requireNonNull(first)), FocusOrigin.GAMEPAD));
                for (int i = 1; i <= 12; i++) {
                    assertTrue(focus.moveFocusDirection(FocusDirection.DOWN, FocusOrigin.GAMEPAD));
                    host.commit();
                    assertSame(useGrid ? Objects.requireNonNull(grid.realizedItem(i * 3)).children().getFirst() : cells.get(i),
                            Objects.requireNonNull(focus.currentFocus()).widget(), "step " + i);
                }
                assertTrue((useGrid ? grid.scrollY() : table.scrollY()) > 0);
            }
        }
    }
}
