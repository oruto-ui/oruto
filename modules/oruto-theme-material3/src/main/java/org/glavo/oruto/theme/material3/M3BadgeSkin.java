package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.BadgeVariant;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.span;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 badge rendering a `6dp` notification dot or a `16dp`-tall pill.
@NotNullByDefault
final class M3BadgeSkin implements ControlSkin<BadgeWidget> {
    /// Cached label layout for the current badge content.
    private @Nullable TextLayoutResult caption;

    /// Sizes empty dot badges to `6x6dp` and label badges to fixed `16dp`-tall pills (`4dp` inline padding).
    @Override
    public LayoutMetrics measure(BadgeWidget c, LayoutContext cx, BoxConstraints limits) {
        if (c.isDot()) return measureBox(c, limits, 6f, 6f);
        if (c.semanticRole() == null) return measureBox(c, limits, 0f, 0f);
        caption = label(c, c.label(), tokens(c).typography().labelSmall());
        float h = 16f;
        float w = span(advance(c, caption, c.label()), c.icon(), null, 12f, ICON_GAP);
        return measureBox(c, limits, Math.max(h, w + 8f), h);
    }

    /// Paints MD3 solid, subtle, or outlined pill badges with explicit `on*` pairing without disabling.
    @Override
    public void paint(BadgeWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty() || c.semanticRole() == null) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean isDark = c.theme().appearance() == ThemeAppearance.DARK;
        Color tint = c.tone() == Tone.NEGATIVE ? colors.error() : toneColor(c.tone(), tokens, isDark);

        if (c.isDot()) {
            canvas.fillCircle(box.centerX(), box.centerY(), Math.min(3f, Math.min(box.width(), box.height()) / 2f),
                    Brush.solid(tint));
            return;
        }
        float radius = thickness(c, box) / 2f;
        var shape = rounded(box, radius);
        Color ink;
        if (c.variant() == BadgeVariant.SOLID) {
            canvas.fillRoundedRect(shape, Brush.solid(tint));
            ink = onToneColor(c.tone(), tokens, isDark);
        } else if (c.variant() == BadgeVariant.OUTLINE) {
            border(canvas, box, radius, 1f, tint);
            ink = tint;
        } else {
            canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.composite(colors.surface(), tint, 0.14f)));
            ink = tint;
        }
        content(c, canvas, box, caption, c.icon(), null, 12f, ICON_GAP, ICON_STROKE, ink);
    }
}
