package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 113A dual-mode rotary editing across widgets and direct activation on toggles/checkboxes.
@NotNullByDefault
final class WidgetsRotaryEditModeTest {
    private static Environment env() {
        return Environment.empty()
                .with(Theme.KEY, Themes.light())
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    @Test
    void editModeStepsAllSupportedControlsAndSliderContinuousDelta() {
        var num = NumberFieldWidget.of(10).range(0, 20).step(2);
        var combo = ComboBoxWidget.of(List.of("A", "B", "C", "D"), "A");
        var tabs = TabsWidget.of(List.of(
                TabItem.of("t1", "Tab 1", () -> TextWidget.of("1")),
                TabItem.of("t2", "Tab 2", () -> TextWidget.of("2")),
                TabItem.of("t3", "Tab 3", () -> TextWidget.of("3"))
        ), "t1");
        var radio = RadioGroupWidget.of(List.of(
                new RadioOption<>("r1", "One"),
                new RadioOption<>("r2", "Two"),
                new RadioOption<>("r3", "Three")
        ), "r1");
        var seg = SegmentedControlWidget.of(List.of(
                SegmentOption.of("s1", "S1"),
                SegmentOption.of("s2", "S2"),
                SegmentOption.of("s3", "S3")
        ), "s1");
        var date = DatePickerWidget.of(LocalDate.of(2026, 6, 10));
        var slider = SliderWidget.of(0, 10, 1, 5);

        assertTrue(num.supportsEditMode(null));
        assertTrue(num.handleEditStep(null, 2));
        assertEquals(14.0, num.value(), 1e-6);
        assertTrue(num.handleEditStep(null, -1));
        assertEquals(12.0, num.value(), 1e-6);

        assertTrue(combo.supportsEditMode(null));
        assertTrue(combo.handleEditStep(null, 2));
        assertEquals("C", combo.value());
        assertTrue(combo.handleEditStep(null, -1));
        assertEquals("B", combo.value());

        assertTrue(tabs.supportsEditMode(null));
        assertTrue(tabs.handleEditStep(null, 2));
        assertEquals("t3", tabs.selectedKey());
        assertTrue(tabs.handleEditStep(null, -1));
        assertEquals("t2", tabs.selectedKey());

        assertTrue(radio.supportsEditMode(null));
        assertTrue(radio.handleEditStep(null, 2));
        assertEquals("r3", radio.selected());
        assertTrue(radio.handleEditStep(null, -1));
        assertEquals("r2", radio.selected());

        assertTrue(seg.supportsEditMode(null));
        assertTrue(seg.handleEditStep(null, 2));
        assertEquals("s3", seg.selected());
        assertTrue(seg.handleEditStep(null, -1));
        assertEquals("s2", seg.selected());

        assertTrue(date.supportsEditMode(null));
        assertTrue(date.handleEditStep(null, 3));
        assertEquals(LocalDate.of(2026, 6, 13), date.value());
        assertTrue(date.handleEditStep(null, -1));
        assertEquals(LocalDate.of(2026, 6, 12), date.value());

        assertTrue(slider.supportsEditMode(null));
        assertTrue(slider.handleRotaryDelta(null, 2.0f));
        assertEquals(7.0, slider.value(), 1e-6);

        // ToggleSwitch and Checkbox are NOT FocusEditable so CONFIRM toggles them directly.
        assertFalse(((Object) ToggleSwitchWidget.of("T", false)) instanceof FocusEditable);
        assertFalse(((Object) CheckboxWidget.of("C", CheckState.UNCHECKED)) instanceof FocusEditable);
        try (var h = HeadlessTestPlatform.create(new Size(320, 120), 1f, Color.WHITE)) {
            var toggle = ToggleSwitchWidget.of("Flag", false);
            var check = CheckboxWidget.of("Agree", CheckState.UNCHECKED);
            h.mount(org.glavo.oruto.core.widgets.FlexWidget.create(
                    org.glavo.oruto.core.widgets.FlexDirection.BLOCK).children(toggle, check), env());
            h.runtime().focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(toggle), false);
            h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.UINavigationEvent(
                    org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, false, 1L, 100L));
            assertTrue(toggle.checked());

            h.runtime().focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(check), false);
            h.runtime().inputDispatcher().dispatch(new org.glavo.oruto.core.input.UINavigationEvent(
                    org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM, false, 1L, 200L));
            assertEquals(CheckState.CHECKED, check.state());
        }
    }
}
