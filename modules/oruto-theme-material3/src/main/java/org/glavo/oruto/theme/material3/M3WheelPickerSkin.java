package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.WheelPickerWidget;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Material Design 3 skin for {@link WheelPickerWidget} featuring a {@code secondaryContainer} /
/// {@code outlineVariant} selection band and MD3 {@code titleMedium} / {@code bodyMedium} typography.
@NotNullByDefault
final class M3WheelPickerSkin<T> implements ControlSkin<WheelPickerWidget<T>> {
    @Override
    public LayoutMetrics measure(WheelPickerWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        var tokens = Material3Tokens.from(c.environment());
        var title = tokens.typography().titleMedium();
        return c.measurePreferred(limits, title.fontSize(), title.fontWeight());
    }

    @Override
    public void paint(WheelPickerWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var tokens = Material3Tokens.from(c.environment());
        var scheme = tokens.colors();
        var title = tokens.typography().titleMedium();
        var body = tokens.typography().bodyMedium();
        boolean disabled = c.isEffectivelyDisabled();
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        float itemH = c.effectiveItemHeight();

        if (c.showSelectionBand()) {
            var band = new Rect(box.x() + 2f, box.centerY() - itemH * 0.5f,
                    Math.max(0f, box.width() - 4f), itemH);
            var shape = rounded(band, tokens.shapes().medium());
            Color fill = disabled ? theme.palette().surfaceSubtle() : scheme.secondaryContainer();
            canvas.fillRoundedRect(shape, Brush.solid(fill));
            canvas.strokeRoundedRect(shape, focused ? 2f : 1f,
                    Brush.solid(focused ? scheme.primary() : hc ? scheme.outline() : scheme.outlineVariant()));
        }

        Color centerInk = disabled
                ? theme.palette().textDisabled()
                : (c.showSelectionBand() ? scheme.onSecondaryContainer() : scheme.onSurface());
        Color outerInk = disabled ? theme.palette().textDisabled() : scheme.onSurfaceVariant();
        c.paintRows(canvas, box, centerInk, outerInk,
                title.fontSize(), body.fontSize(), title.fontWeight(), body.fontWeight());

        if (focused && !c.showSelectionBand()) {
            c.paintFocusRing(canvas, box, tokens.shapes().medium(), null);
        }
    }
}
