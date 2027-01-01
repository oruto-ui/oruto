package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.ThemedControl;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.pickOnColor;

/// Shared logical-coordinate layout, elevation, state-layer, focus-ring, and pure-vector icon helpers for MD3 skins.
@NotNullByDefault
final class M3Drawing {
    /// Spacing between command icons and labels.
    static final float ICON_GAP = 8f;
    /// Stroke width of command icons.
    static final float ICON_STROKE = 1.8f;

    /// Static drawing helpers only.
    private M3Drawing() {}

    /// Resolves active Material 3 tokens for any control.
    static Material3Tokens tokens(Control<?, ?> c) {
        return Material3Tokens.from(c.environment());
    }

    /// Computes Classic MD3 interactive heights (`32dp` compact, `40dp` comfortable, `48dp` touch for size M).
    static float height(Theme theme, ControlSize size) {
        int delta = switch (theme.density()) {
            case COMPACT -> -8;
            case COMFORTABLE -> 0;
            case TOUCH -> 8;
        };
        float base = switch (size) {
            case XS -> 32f;
            case S -> 36f;
            case M -> 40f;
            case L -> 44f;
            case XL -> 48f;
        };
        return Math.max(24f, base + delta);
    }

    /// Computes MD3 heights honoring Expressive size tiers (`32 / 36 / 40 / 56 / 96` at comfortable density).
    static float height(Theme theme, Material3Tokens tokens, ControlSize size) {
        if (!tokens.motion().expressive()) {
            return height(theme, size);
        }
        int delta = switch (theme.density()) {
            case COMPACT -> -8;
            case COMFORTABLE -> 0;
            case TOUCH -> 8;
        };
        float base = switch (size) {
            case XS -> 32f;
            case S -> 36f;
            case M -> 40f;
            case L -> 56f;
            case XL -> 96f;
        };
        return Math.max(24f, base + delta);
    }

    /// Computes MD3 height for {@code c} using its active theme density and motion scheme.
    static float height(ThemedControl<?> c, ControlSize size) {
        return height(c.theme(), tokens(c), size);
    }

    /// Computes resting corner radius for square MD3 Expressive buttons at block extent {@code block}.
    static float squareRestRadius(Material3Tokens tokens, float block) {
        if (block >= 96f) return tokens.shapes().extraLarge();
        if (block >= 56f) return tokens.shapes().large();
        return tokens.shapes().medium();
    }

    /// Computes MD3 Expressive icon button width for {@code width} tier and block height {@code h}.
    static float iconButtonWidth(M3IconButtonWidth width, float h) {
        return switch (width) {
            case DEFAULT -> h;
            case NARROW -> {
                if (h == 32f) yield 28f;
                if (h == 36f || h == 40f) yield 32f;
                if (h == 56f) yield 48f;
                if (h == 96f) yield 64f;
                yield Math.max(24f, Math.round(h * 0.8f / 4f) * 4f);
            }
            case WIDE -> {
                if (h == 32f) yield 40f;
                if (h == 36f) yield 48f;
                if (h == 40f) yield 52f;
                if (h == 56f) yield 72f;
                if (h == 96f) yield 128f;
                yield Math.round(h * 1.3f / 4f) * 4f;
            }
        };
    }

    /// Shapes a single line label using an MD3 typography role including line-height multiplier and letter spacing.
    static @Nullable TextLayoutResult label(ThemedControl<?> c, String text,
                                            Material3TypeScale.TypeRole role) {
        return text.isEmpty() ? null
                : c.shapeText(text, role.fontWeight(), c.environment().get(Environment.WRITING_MODE),
                        role.fontSize(), role.lineHeight() / role.fontSize(), role.letterSpacing());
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
            case POSITIVE, WARNING -> pickOnColor(toneColor(tone, tokens, isDark));
            case NEGATIVE -> c.onError();
        };
    }

    /// Draws a checkmark centered inside {@code box} using {@link VectorIcons}.
    static void drawCheckmark(Canvas canvas, Rect box, Color color, float strokeWidth) {
        VectorIcons.paint(canvas, StandardIcon.CHECK, box, color, strokeWidth);
    }

    /// Draws a horizontal minus/indeterminate bar centered inside {@code box} using {@link VectorIcons}.
    static void drawMinus(Canvas canvas, Rect box, Color color, float strokeWidth) {
        VectorIcons.paint(canvas, StandardIcon.MINUS, box, color, strokeWidth);
    }

    /// Draws a close (X) icon centered inside {@code box} using {@link VectorIcons}.
    static void drawClose(Canvas canvas, Rect box, Color color, float strokeWidth) {
        VectorIcons.paint(canvas, StandardIcon.CLOSE, box, color, strokeWidth);
    }

    /// Draws a downward chevron inside {@code box} using {@link VectorIcons}.
    static void drawChevronDown(Canvas canvas, Rect box, Color color, float strokeWidth) {
        VectorIcons.paint(canvas, StandardIcon.CHEVRON_DOWN, box, color, strokeWidth);
    }

    /// Draws an upward chevron inside {@code box} using {@link VectorIcons}.
    static void drawChevronUp(Canvas canvas, Rect box, Color color, float strokeWidth) {
        VectorIcons.paint(canvas, StandardIcon.CHEVRON_UP, box, color, strokeWidth);
    }
}
