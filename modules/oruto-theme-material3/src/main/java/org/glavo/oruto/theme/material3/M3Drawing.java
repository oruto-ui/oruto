package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.ThemedControl;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared logical-coordinate layout, elevation, state-layer, focus-ring, and pure-vector icon helpers for MD3 skins.
@NotNullByDefault
final class M3Drawing {
    /// Static drawing helpers only.
    private M3Drawing() {}

    /// Resolves active Material 3 tokens for any control.
    static Material3Tokens tokens(Control<?, ?> c) {
        return Material3Tokens.from(c.environment());
    }

    /// Computes MD3 interactive heights (`32dp` compact, `40dp` comfortable, `48dp` touch for size M).
    static float height(Theme theme, ControlSize size) {
        int base = switch (theme.density()) {
            case COMPACT -> 32;
            case COMFORTABLE -> 40;
            case TOUCH -> 48;
        };
        return Math.max(24f, base + (size.ordinal() - 1) * 4f);
    }

    /// Constrains logical inline and block dimensions in the control's active writing mode.
    static LayoutMetrics measureBox(ThemedControl<?> c, BoxConstraints limits, float inline, float block) {
        return org.glavo.oruto.widgets.SkinDrawing.measureBox(c, limits, inline, block);
    }

    /// Inline length of a physical box.
    static float length(ThemedControl<?> c, Rect b) {
        return org.glavo.oruto.widgets.SkinDrawing.length(c, b);
    }

    /// Block thickness of a physical box.
    static float thickness(ThemedControl<?> c, Rect b) {
        return org.glavo.oruto.widgets.SkinDrawing.thickness(c, b);
    }

    /// Centers a slot on the block axis at the requested logical inline offset.
    static Rect slot(ThemedControl<?> c, Rect b, float start, float span, float block) {
        return org.glavo.oruto.widgets.SkinDrawing.slot(c, b, start, span, block);
    }

    /// Shapes a single line label using an MD3 typography role including line-height multiplier and letter spacing.
    static @Nullable TextLayoutResult label(ThemedControl<?> c, String text,
                                            Material3TypeScale.TypeRole role) {
        return text.isEmpty() ? null
                : c.shapeText(text, role.fontWeight(), c.environment().get(Environment.WRITING_MODE),
                        role.fontSize(), role.lineHeight() / role.fontSize(), role.letterSpacing());
    }

    /// Shapes a single line label matching control density and weight.
    static @Nullable TextLayoutResult label(ThemedControl<?> c, String text, ControlSize size, int weight) {
        return org.glavo.oruto.widgets.SkinDrawing.label(c, text, size, weight);
    }

    /// Reserves approximate inline advance when no font chain is installed.
    static float advance(ThemedControl<?> c, @Nullable TextLayoutResult text, String fallback) {
        return org.glavo.oruto.widgets.SkinDrawing.advance(c, text, fallback);
    }

    /// Paints a shaped label centered on both axes.
    static void centered(Canvas canvas, Rect b, @Nullable TextLayoutResult text, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.centered(canvas, b, text, ink);
    }

    /// Paints a shaped label starting at its logical inline start.
    static void text(ThemedControl<?> c, Canvas canvas, Rect b, float start,
                     @Nullable TextLayoutResult text, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.text(c, canvas, b, start, text, ink);
    }

    /// Combined inline span for a label plus optional leading/trailing icons separated by 8dp gaps.
    static float span(float label, @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge) {
        return org.glavo.oruto.widgets.SkinDrawing.span(label, leading, trailing, edge, 8f);
    }

    /// Centers and clips a command label alongside optional logical leading and trailing icons.
    static void content(ThemedControl<?> c, Canvas canvas, Rect box, @Nullable TextLayoutResult label,
                        @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.content(c, canvas, box, label, leading, trailing, edge, 8f, 1.8f, ink);
    }

    /// Caps a uniform corner radius to half the shorter rectangle side.
    static RoundedRect rounded(Rect b, float radius) {
        return org.glavo.oruto.widgets.SkinDrawing.rounded(b, radius);
    }

    /// Strokes entirely inside the silhouette bounds with uniform corner radius.
    static void border(Canvas canvas, Rect b, float radius, float width, Color color) {
        org.glavo.oruto.widgets.SkinDrawing.border(canvas, b, radius, width, color);
    }

    /// Strokes entirely inside the silhouette bounds while preserving per-corner radii.
    static void border(Canvas canvas, Rect b, CornerRadii radii, float width, Color color) {
        org.glavo.oruto.widgets.SkinDrawing.border(canvas, b, radii, width, color);
    }

    /// Returns a copy of `color` with replaced alpha.
    static Color withAlpha(Color color, float alpha) {
        return org.glavo.oruto.theme.ThemeContrast.withAlpha(color, alpha);
    }

    /// Paints a 3dp MD3 outer focus indicator ring on `FOCUS_VISIBLE`, constrained inside `clip`.
    static void focusRing(Control<?, ?> c, Canvas canvas, Rect clip, Rect box, float radius,
                          @Nullable PartId part, Material3Tokens tokens) {
        outerFocusRing(c, canvas, clip, box, radius, part, tokens);
    }

    /// Paints a 3dp MD3 outer focus indicator ring with a 2dp offset on `FOCUS_VISIBLE` when enabled.
    static void outerFocusRing(Control<?, ?> c, Canvas canvas, Rect clip, Rect box, float radius,
                               @Nullable PartId part, Material3Tokens tokens) {
        outerFocusRing(c, canvas, clip, box, CornerRadii.all(radius), part, tokens);
    }

    /// Paints a 3dp MD3 outer focus indicator ring preserving sharp `0f` corners and per-corner radii.
    static void outerFocusRing(Control<?, ?> c, Canvas canvas, Rect clip, Rect box, CornerRadii radii,
                               @Nullable PartId part, Material3Tokens tokens) {
        org.glavo.oruto.widgets.SkinDrawing.outerFocusRing(c, canvas, clip, box, radii, part,
                3f, 2f, tokens.colors().secondary());
    }

    /// Paints a 3dp MD3 inner focus indicator ring inside `box` on `FOCUS_VISIBLE` when enabled.
    static void innerFocusRing(Control<?, ?> c, Canvas canvas, Rect box, float radius,
                               @Nullable PartId part, Material3Tokens tokens) {
        innerFocusRing(c, canvas, box, CornerRadii.all(radius), part, tokens);
    }

    /// Paints a 3dp MD3 inner focus indicator ring preserving per-corner radii inside `box`.
    static void innerFocusRing(Control<?, ?> c, Canvas canvas, Rect box, CornerRadii radii,
                               @Nullable PartId part, Material3Tokens tokens) {
        org.glavo.oruto.widgets.SkinDrawing.innerFocusRing(c, canvas, box, radii, part,
                3f, tokens.colors().secondary());
    }

    /// Maps semantic widget tone onto MD3 palette colors.
    static Color toneColor(Tone tone, Material3Tokens tokens, boolean isDark) {
        var c = tokens.colors();
        return switch (tone) {
            case NEUTRAL -> c.onSurfaceVariant();
            case ACCENT -> c.primary();
            case INFORMATIVE -> c.tertiary();
            case POSITIVE -> isDark ? Color.argb8(0xFF81C784) : Color.argb8(0xFF146C2E);
            case WARNING -> isDark ? Color.argb8(0xFFFFB74D) : Color.argb8(0xFF8A5000);
            case NEGATIVE -> c.error();
        };
    }

    /// Maps semantic widget tone to its paired foreground `on*` color.
    static Color onToneColor(Tone tone, Material3Tokens tokens, boolean isDark) {
        var c = tokens.colors();
        return switch (tone) {
            case NEUTRAL -> c.surface();
            case ACCENT -> c.onPrimary();
            case INFORMATIVE -> c.onTertiary();
            case POSITIVE, WARNING -> onSolid(toneColor(tone, tokens, isDark));
            case NEGATIVE -> c.onError();
        };
    }

    /// Draws a pure-vector checkmark centered inside `box`.
    static void drawCheckmark(Canvas canvas, Rect box, Color color, float strokeWidth) {
        var path = Path.builder();
        path.moveTo(box.x() + box.width() * 0.18f, box.y() + box.height() * 0.52f);
        path.lineTo(box.x() + box.width() * 0.42f, box.y() + box.height() * 0.76f);
        path.lineTo(box.x() + box.width() * 0.84f, box.y() + box.height() * 0.26f);
        canvas.strokePath(path.build(), Stroke.width(strokeWidth).capRound().joinRound(), Brush.solid(color));
    }

    /// Draws a pure-vector horizontal minus/indeterminate bar centered inside `box`.
    static void drawMinus(Canvas canvas, Rect box, Color color, float strokeWidth) {
        var path = Path.builder();
        path.moveTo(box.x() + box.width() * 0.20f, box.centerY());
        path.lineTo(box.x() + box.width() * 0.80f, box.centerY());
        canvas.strokePath(path.build(), Stroke.width(strokeWidth).capRound(), Brush.solid(color));
    }

    /// Draws a pure-vector close (X) icon centered inside `box`.
    static void drawClose(Canvas canvas, Rect box, Color color, float strokeWidth) {
        var path = Path.builder();
        float x0 = box.x() + box.width() * 0.22f;
        float x1 = box.x() + box.width() * 0.78f;
        float y0 = box.y() + box.height() * 0.22f;
        float y1 = box.y() + box.height() * 0.78f;
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.moveTo(x1, y0);
        path.lineTo(x0, y1);
        canvas.strokePath(path.build(), Stroke.width(strokeWidth).capRound(), Brush.solid(color));
    }

    /// Draws a pure-vector downward chevron inside `box`.
    static void drawChevronDown(Canvas canvas, Rect box, Color color, float strokeWidth) {
        var path = Path.builder();
        path.moveTo(box.x() + box.width() * 0.22f, box.y() + box.height() * 0.36f);
        path.lineTo(box.centerX(), box.y() + box.height() * 0.66f);
        path.lineTo(box.x() + box.width() * 0.78f, box.y() + box.height() * 0.36f);
        canvas.strokePath(path.build(), Stroke.width(strokeWidth).capRound().joinRound(), Brush.solid(color));
    }

    /// Draws a pure-vector upward chevron inside `box`.
    static void drawChevronUp(Canvas canvas, Rect box, Color color, float strokeWidth) {
        var path = Path.builder();
        path.moveTo(box.x() + box.width() * 0.22f, box.y() + box.height() * 0.64f);
        path.lineTo(box.centerX(), box.y() + box.height() * 0.34f);
        path.lineTo(box.x() + box.width() * 0.78f, box.y() + box.height() * 0.64f);
        canvas.strokePath(path.build(), Stroke.width(strokeWidth).capRound().joinRound(), Brush.solid(color));
    }

    /// Draws a pure-vector right-pointing chevron inside `box`.
    static void drawChevronRight(Canvas canvas, Rect box, Color color, float strokeWidth) {
        var path = Path.builder();
        path.moveTo(box.x() + box.width() * 0.36f, box.y() + box.height() * 0.22f);
        path.lineTo(box.x() + box.width() * 0.66f, box.centerY());
        path.lineTo(box.x() + box.width() * 0.36f, box.y() + box.height() * 0.78f);
        canvas.strokePath(path.build(), Stroke.width(strokeWidth).capRound().joinRound(), Brush.solid(color));
    }

    /// Chooses readable foreground ink on top of an opaque solid badge fill.
    static Color onSolid(Color fill) {
        return org.glavo.oruto.theme.ThemeContrast.pickOnColor(fill);
    }
}
