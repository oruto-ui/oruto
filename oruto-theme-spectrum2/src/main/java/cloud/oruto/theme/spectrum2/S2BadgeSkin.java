package cloud.oruto.theme.spectrum2;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.control.ControlSkin;
import cloud.oruto.core.layout.*;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.widgets.Badge;
import cloud.oruto.widgets.BadgeVariant;
import cloud.oruto.widgets.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static cloud.oruto.theme.spectrum2.S2Drawing.*;

/// Status lozenge with a compact notification-dot alternative.
@NotNullByDefault
final class S2BadgeSkin implements ControlSkin<Badge> {
    /// Shaped status text for the current value.
    private @Nullable TextLayoutResult caption;

    /// Collapses empty counts while retaining space for icon-only badges.
    @Override public LayoutMetrics measure(Badge c, LayoutContext cx, BoxConstraints limits) {
        if (c.isDot()) return measureBox(c, limits, 8, 8);
        if (c.semanticRole() == null) return measureBox(c, limits, 0, 0);
        caption = label(c, c.label(), c.size(), 600);
        float width = span(advance(c, caption, c.label()), c.icon(), null, 12);
        float height = c.theme().height(c.size()) - 4;
        return measureBox(c, limits, Math.max(height, width + 14), height);
    }

    /// Uses a pill for counts and six-unit corners for text badges.
    @Override public void paint(Badge c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty() || c.semanticRole() == null) return;
        var p = c.theme().palette();
        var tint = c.isEffectivelyDisabled() ? p.textDisabled() : tone(c.tone(), p);
        if (c.isDot()) {
            canvas.fillCircle(box.centerX(), box.centerY(), Math.min(4, Math.min(box.width(), box.height()) / 2),
                    Brush.solid(tint));
            return;
        }
        float radius = c.label().chars().allMatch(ch -> Character.isDigit(ch) || ch == '+') ? thickness(c, box) / 2 : 6;
        boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        if (c.variant() == BadgeVariant.SOLID) {
            canvas.fillRoundedRect(rounded(box, radius), Brush.solid(tint));
        } else if (c.variant() == BadgeVariant.OUTLINE || contrast) {
            border(canvas, box, radius, 1.5f, tint);
        } else {
            canvas.fillRoundedRect(rounded(box, radius), Brush.solid(p.surface().lerpOklab(tint, .12f)));
        }
        var ink = c.variant() == BadgeVariant.SOLID ? onSolid(tint) : tint;
        content(c, canvas, box, caption, c.icon(), null, 12, ink);
    }
}
