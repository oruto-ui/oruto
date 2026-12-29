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
        for (@Nullable Widget node = widget; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        return false;
    }

    /// Draws a `3dp` MD3 outer focus indicator ring with `2dp` offset on `FOCUS_VISIBLE` when enabled.
    static void outerFocusRing(Widget owner, Canvas canvas, Rect clip, Rect box, float radius) {
        outerFocusRing(owner, canvas, clip, box, CornerRadii.all(radius));
    }

    /// Draws a `3dp` MD3 outer focus indicator ring preserving per-corner radii and sharp `0f` corners.
    static void outerFocusRing(Widget owner, Canvas canvas, Rect clip, Rect box, CornerRadii radii) {
        if (isEffectivelyDisabled(owner) || (owner.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) == 0) {
            return;
        }
        float room = Math.min(Math.min(box.x() - clip.x(), clip.maxX() - box.maxX()),
                Math.min(box.y() - clip.y(), clip.maxY() - box.maxY()));
        float expansion = Math.clamp(room, 0f, FOCUS_RING_WIDTH + FOCUS_RING_OFFSET);
        var outer = box.outset(expansion, expansion).intersect(clip);
        if (outer.isEmpty()) return;
        float maxR = Math.min(outer.width(), outer.height()) / 2f;
        var outerRadii = new CornerRadii(
                radii.topLeft() > 0f ? Math.min(maxR, radii.topLeft() + expansion) : 0f,
                radii.topRight() > 0f ? Math.min(maxR, radii.topRight() + expansion) : 0f,
                radii.bottomRight() > 0f ? Math.min(maxR, radii.bottomRight() + expansion) : 0f,
                radii.bottomLeft() > 0f ? Math.min(maxR, radii.bottomLeft() + expansion) : 0f);
        strokeInside(canvas, outer, outerRadii, FOCUS_RING_WIDTH,
                Material3Tokens.from(owner.environment()).colors().secondary());
    }

    /// Draws a `3dp` MD3 inner focus indicator ring inside `box` on `FOCUS_VISIBLE` when enabled.
    static void innerFocusRing(Widget owner, Canvas canvas, Rect box, CornerRadii radii) {
        if (isEffectivelyDisabled(owner) || (owner.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) == 0) {
            return;
        }
        strokeInside(canvas, box, radii, FOCUS_RING_WIDTH,
                Material3Tokens.from(owner.environment()).colors().secondary());
    }

    /// Strokes strictly inside `bounds` while keeping sharp `0f` corners unrounded.
    private static void strokeInside(Canvas canvas, Rect bounds, CornerRadii radii,
                                     float width, org.glavo.oruto.base.color.Color color) {
        float half = width / 2f;
        var inset = bounds.inset(half, half);
        if (inset.isEmpty()) return;
        float maxR = Math.min(inset.width(), inset.height()) / 2f;
        var inner = new CornerRadii(
                Math.min(maxR, Math.max(0f, radii.topLeft() - half)),
                Math.min(maxR, Math.max(0f, radii.topRight() - half)),
                Math.min(maxR, Math.max(0f, radii.bottomRight() - half)),
                Math.min(maxR, Math.max(0f, radii.bottomLeft() - half)));
        canvas.strokeRoundedRect(RoundedRect.of(inset, inner), width, Brush.solid(color));
    }
}
