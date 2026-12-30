package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.theme.*;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Exercises default and explicit skins across control families.
@NotNullByDefault
final class UniversalSkinProviderTest {
    /// Fixed geometry identifies the registry used during layout.
    @NotNullByDefault
    private record Sample<C extends Control<?, ?>>(int height) implements ControlSkin<C> {
        /// Reserves the registry's preferred height.
        @Override public LayoutMetrics measure(C control, LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(40, height);
        }

        /// The test needs only geometry.
        @Override public void paint(C control, Canvas canvas, Rect bounds, float scale) {}
    }

    /// Registers a fresh factory for each concrete type.
    private static Theme theme(int height) {
        return Themes.light().withSkins(SkinRegistry.EMPTY
                .with(RangeSlider.class, () -> new Sample<>(height))
                .with(Button.class, () -> new Sample<>(height))
                .with(TextInput.class, () -> new Sample<>(height))
                .with(TextEditorWidget.class, () -> new Sample<>(height))
                .with(SliderWidget.class, () -> new Sample<>(height)));
    }

    /// A live registry change preserves mounts and explicit overrides.
    @Test void switchRegistry() {
        var signal = Signal.of(theme(20));
        var range = RangeSlider.of(0, 10, 1, 2, 8);
        var button = Button.of("Test", () -> {});
        var input = TextInput.create();
        var editor = TextEditorWidget.of("");
        var slider = SliderWidget.of(0, 10, 1, 5);
        var local = new Sample<Button>(15);
        var fixed = Button.of("Fixed", () -> {}).skin(local);
        var controls = List.<Control<?, ?>>of(range, button, input, editor, slider);
        try (var app = HeadlessTestPlatform.create(new Size(400, 400), 1, Color.WHITE)) {
            app.mount(ColumnWidget.create().children(range, button, input, editor, slider, fixed),
                    Theme.dynamic(signal).environment());
            var mounts = controls.stream().map(Control::mountId).toList();
            for (var control : controls) {
                assertEquals(20, Objects.requireNonNull(control.layoutGeometry()).logicalBounds().height());
                assertEquals(new Sample<>(20), control.skin());
                assertSame(control.skin(), control.skin());
            }
            assertSame(local, fixed.skin());
            app.runtime().runEventBatch(() -> signal.set(theme(30)));
            app.commit();
            assertEquals(mounts, controls.stream().map(Control::mountId).toList());
            for (var control : controls) {
                assertEquals(30, Objects.requireNonNull(control.layoutGeometry()).logicalBounds().height());
                assertEquals(new Sample<>(30), control.skin());
            }
            assertEquals(15, Objects.requireNonNull(fixed.layoutGeometry()).logicalBounds().height());
            assertSame(local, fixed.skin());
        }
    }
}
