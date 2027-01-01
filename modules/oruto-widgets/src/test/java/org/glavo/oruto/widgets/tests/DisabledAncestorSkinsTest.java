package org.glavo.oruto.widgets.tests;

import java.time.LocalTime;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.TimePickerWidget;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNullByDefault;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies controls honor disabled ancestor containers via {@link SkinDrawing#isEffectivelyDisabled}.
@NotNullByDefault
final class DisabledAncestorSkinsTest {
    /// ComboBoxWidget, TimePickerWidget, and TextFieldWidget report disabled state when wrapped in a disabled ancestor.
    @Test
    void controlsHonorDisabledAncestor() {
        var choice = ComboBoxWidget.of(List.of("A", "B"), "A");
        var picker = TimePickerWidget.of(LocalTime.NOON);
        var field = TextFieldWidget.of("hello");
        var parent = BoxWidget.create().child(FlexWidget.create(FlexDirection.COLUMN).children(choice, picker, field)).disabled(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(320f, 240f), 1f, Color.WHITE);
            ui.mount(parent);
            ui.commitFrame(1L);

            assertTrue(SkinDrawing.isEffectivelyDisabled(choice));
            assertTrue(SkinDrawing.isEffectivelyDisabled(picker));
            assertTrue(SkinDrawing.isEffectivelyDisabled(field));
            assertFalse(picker.supportsEditMode(null));
            choice.open();
            assertFalse(choice.isExpanded());
            picker.open();
            assertFalse(picker.isOpen());
        }
    }
}
