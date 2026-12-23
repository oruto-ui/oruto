package cloud.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.control.ControlSkin;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.layout.*;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.test.HeadlessTestPlatform;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.theme.*;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Checks presentation independently from the behavior and mount identity.
@NotNullByDefault
final class ThemeAndContrastTest {
    /// Relative luminance in linear sRGB.
    private static double luminance(Color color) {
        var c = color.toLinearSrgb();
        return .2126 * c.c0() + .7152 * c.c1() + .0722 * c.c2();
    }

    /// Symmetric WCAG contrast ratio.
    private static void contrast(Color a, Color b, double minimum) {
        double x = luminance(a), y = luminance(b);
        double ratio = (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
        assertTrue(ratio >= minimum, () -> a + " against " + b + " gives " + ratio);
    }

    /// Default foregrounds, button states and interactive outlines.
    @Test
    void contrast() {
        for (var t : List.of(Themes.light(), Themes.dark(), Themes.highContrast())) {
            var p = t.palette();
            double minimum = t == Themes.highContrast() ? 7 : 4.5;
            for (var bg : List.of(p.canvas(), p.surface(), p.surfaceElevated(), p.surfaceSubtle(),
                    p.surfaceHover(), p.surfaceActive(), p.selectionFill())) {
                contrast(p.textPrimary(), bg, minimum);
                contrast(p.textSecondary(), bg, minimum);
            }
            for (var bg : List.of(p.accent(), p.accentHover(), p.accentActive())) contrast(p.onAccent(), bg, minimum);
            for (var bg : List.of(p.negative(), p.negativeHover())) contrast(p.onNegative(), bg, minimum);
            for (var line : List.of(p.border(), p.borderStrong(), p.focusRing(), p.accent())) {
                contrast(line, p.surface(), 3);
                contrast(line, p.canvas(), 3);
            }
        }
    }

    /// Every scale adjusts type and layout together.
    @Test
    void scale() {
        var t = Themes.light();
        assertEquals(26, t.withDensity(Density.COMPACT).height(ControlSize.M));
        assertEquals(32, t.height(ControlSize.M));
        assertEquals(40, t.withDensity(Density.TOUCH).height(ControlSize.M));
        for (var size : ControlSize.values()) {
            assertTrue(t.withDensity(Density.COMPACT).fontSize(size) < t.fontSize(size));
            assertTrue(t.withDensity(Density.TOUCH).padding(size) > t.padding(size));
        }
        assertEquals(ThemeAppearance.HIGH_CONTRAST,
                Theme.from(Environment.empty().with(Environment.HIGH_CONTRAST, true)).appearance());
    }

    /// A local presentation switch changes pixels and dimensions without rebuilding its control.
    @Test
    void localTheme() {
        var signal = Signal.of(Themes.light());
        var clicks = new AtomicInteger();
        var outer = ActionButton.of("Outside", () -> {});
        var inner = ActionButton.of("Inside", clicks::incrementAndGet);
        inner.testTag("inside");
        var local = new EnvironmentProvider(Environment.empty().with(Theme.KEY, Theme.dynamic(signal)), inner);
        try (var app = HeadlessTestPlatform.create(new Size(300, 150), 1, Color.WHITE)) {
            app.mount(Column.create().gap(12).children(outer, local));
            var id = inner.mountId();
            var behavior = inner.behavior();
            var initial = app.renderPng(RenderResources.EMPTY);
            app.runtime().runEventBatch(() -> signal.set(Themes.dark().withDensity(Density.TOUCH)));
            app.commit();
            assertSame(Themes.light(), outer.theme());
            assertEquals(ThemeAppearance.DARK, inner.theme().appearance());
            assertEquals(40, app.requireByTestTag("inside").bounds().height());
            assertFalse(Arrays.equals(initial, app.renderPng(RenderResources.EMPTY)));
            var skins = SkinRegistry.EMPTY.with(ActionButton.class, Block::new);
            app.runtime().runEventBatch(() -> signal.set(Themes.light().withSkins(skins)));
            app.commit();
            assertInstanceOf(Block.class, inner.skin());
            assertEquals(56, app.requireByTestTag("inside").bounds().width());
            assertSame(behavior, inner.behavior());
            assertEquals(id, inner.mountId());
            app.click(app.requireByTestTag("inside"));
            assertEquals(1, clicks.get());
        }
    }

    /// An intentionally plain application-defined visual treatment.
    @NotNullByDefault
    private static final class Block implements ControlSkin<ActionButton> {
        /// Uses fixed dimensions within host limits.
        @Override public LayoutMetrics measure(ActionButton control, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(56, 30));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints a colored block without changing the button's interaction logic.
        @Override public void paint(ActionButton control, Canvas canvas, Rect bounds, float scale) {
            canvas.fillRect(bounds, Brush.solid(Color.BLACK));
        }
    }
}
