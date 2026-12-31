package org.glavo.oruto.theme.material3.component;

import java.util.function.Function;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared typography and MD3 focus-indicator helpers for Material Design 3 components.
@NotNullByDefault
final class M3Typography {
    /// MD3 focus indicator stroke thickness in dp.
    static final float FOCUS_RING_WIDTH = 3f;
    /// MD3 outer focus indicator gap from the component edge in dp.
    static final float FOCUS_RING_OFFSET = 2f;

    /// Static helpers only.
    private M3Typography() {}

    /// Applies an MD3 type role's size, weight, line-height multiplier, and letter spacing to `text`.
    static void apply(TextWidget text, Function<Material3TypeScale, Material3TypeScale.TypeRole> selector) {
        var initial = selector.apply(Material3TypeScale.DEFAULT);
        text.lineHeightMultiplier(initial.lineHeight() / initial.fontSize())
                .letterSpacing(initial.letterSpacing());
        text.style(s -> s
                .bind(StyleKey.FONT_SIZE, () -> selector.apply(
                        Material3Tokens.from(text.environment()).typography()).fontSize())
                .bind(StyleKey.FONT_WEIGHT, () -> (float) selector.apply(
                        Material3Tokens.from(text.environment()).typography()).fontWeight()));
    }

    /// Returns whether `widget` or any ancestor widget is disabled.
    static boolean isEffectivelyDisabled(Widget widget) {
        return org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(widget);
    }

    /// Draws a `3dp` MD3 outer focus indicator ring with `2dp` offset on `FOCUS_VISIBLE` when enabled.
    static void outerFocusRing(Widget owner, Canvas canvas, Rect clip, Rect box, float radius) {
        outerFocusRing(owner, canvas, clip, box, CornerRadii.all(radius));
    }

    /// Draws a `3dp` MD3 outer focus indicator ring preserving per-corner radii and sharp `0f` corners.
    static void outerFocusRing(Widget owner, Canvas canvas, Rect clip, Rect box, CornerRadii radii) {
        org.glavo.oruto.widgets.SkinDrawing.outerFocusRing(owner, canvas, clip, box, radii, null,
                FOCUS_RING_WIDTH, FOCUS_RING_OFFSET,
                Material3Tokens.from(owner.environment()).colors().secondary());
    }

    /// Draws a `3dp` MD3 inner focus indicator ring inside `box` on `FOCUS_VISIBLE` when enabled.
    static void innerFocusRing(Widget owner, Canvas canvas, Rect box, CornerRadii radii) {
        org.glavo.oruto.widgets.SkinDrawing.innerFocusRing(owner, canvas, box, radii, null,
                FOCUS_RING_WIDTH,
                Material3Tokens.from(owner.environment()).colors().secondary());
    }
}
