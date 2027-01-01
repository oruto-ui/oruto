package org.glavo.oruto.theme.fluent2.component;

import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared WinUI 3 `36dp` interactive row painting and text-layout caching helper for Fluent 2 list and navigation rows.
@NotNullByDefault
final class Fluent2RowChrome {
    /// Utility holder.
    private Fluent2RowChrome() {}

    /// Paints the rounded `4dp` hover, pressed, or selected pill background and returns its geometry.
    static RoundedRect paintPillBackground(
            Canvas canvas, Rect box, float insetX, float insetY,
            Theme theme, boolean selected, boolean hovered, boolean pressed, boolean useSelectionFill
    ) {
        var pill = RoundedRect.of(box.inset(insetX, insetY), CornerRadii.all(4f));
        if (selected || hovered || pressed) {
            var p = theme.palette();
            Color bg = pressed ? p.surfaceActive()
                    : selected && useSelectionFill ? p.selectionFill()
                    : p.surfaceHover();
            canvas.fillRoundedRect(pill, Brush.solid(bg));
            if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST && selected) {
                canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
            }
        }
        return pill;
    }

    /// Paints WinUI 3's `3dp × 16dp` rounded vertical Accent selection indicator pill.
    static void paintSelectionPillVertical(Canvas canvas, Rect box, Color accent, boolean rtl, float edgeOffset) {
        float pillH = Math.min(16f, Math.max(6f, box.height() - 12f));
        float pillX = rtl ? box.maxX() - edgeOffset - 3f : box.x() + edgeOffset;
        float pillY = box.centerY() - pillH * 0.5f;
        canvas.fillRoundedRect(RoundedRect.of(pillX, pillY, 3f, pillH, 1.5f), Brush.solid(accent));
    }

    /// Paints WinUI 3's `3dp`-tall centered rounded Accent selection indicator bar beneath a horizontal tab.
    static void paintSelectionPillHorizontal(Canvas canvas, Rect box, Color accent) {
        float pw = Math.max(8f, Math.min(box.width() - 12f, box.width() * 0.65f));
        canvas.fillRoundedRect(RoundedRect.of(box.centerX() - pw * 0.5f, box.maxY() - 3f, pw, 3f, 1.5f),
                Brush.solid(accent));
    }

    /// Strokes a `2dp` focus-visible ring around {@code pill}.
    static void paintFocusRing(Canvas canvas, RoundedRect pill, Color focusRing) {
        canvas.strokeRoundedRect(pill, 2f, Brush.solid(focusRing));
    }

    /// Reports whether local pointer coordinates fall inside {@code widget}'s laid-out bounds.
    static boolean isInside(Widget widget, float x, float y) {
        @Nullable var geo = widget.layoutGeometry();
        if (geo == null) return true;
        var bounds = geo.logicalBounds();
        return x >= 0f && y >= 0f && x <= bounds.width() && y <= bounds.height();
    }

    /// Single-slot shaped text cache invalidated whenever label, style metrics, or font environment changes.
    @NotNullByDefault
    static final class CachedTextLayout {
        private @Nullable String text;
        private float fontSize;
        private float weight;
        private float lineHeightRatio;
        private @Nullable FontFallbackChain fonts;
        private @Nullable Locale locale;
        private @Nullable WritingMode writingMode;
        private @Nullable TextDirection direction;
        private @Nullable TextLayoutResult result;
        private boolean valid;

        /// Returns a cached {@link TextLayoutResult}, reshaping only when inputs change.
        @Nullable TextLayoutResult getOrShape(
                Control<?, ?> control, String label, float fontSize, float weight, float lineHeightRatio
        ) {
            var env = control.environment();
            @Nullable FontFallbackChain currentFonts = env.containsLocal(Environment.FONTS)
                    ? env.get(Environment.FONTS) : null;
            var currentLocale = env.get(Environment.LOCALE);
            var currentMode = env.get(Environment.WRITING_MODE);
            var currentDir = env.get(Environment.TEXT_DIRECTION);
            if (valid
                    && Objects.equals(text, label)
                    && Float.compare(this.fontSize, fontSize) == 0
                    && Float.compare(this.weight, weight) == 0
                    && Float.compare(this.lineHeightRatio, lineHeightRatio) == 0
                    && fonts == currentFonts
                    && Objects.equals(locale, currentLocale)
                    && writingMode == currentMode
                    && direction == currentDir) {
                return result;
            }
            text = label;
            this.fontSize = fontSize;
            this.weight = weight;
            this.lineHeightRatio = lineHeightRatio;
            fonts = currentFonts;
            locale = currentLocale;
            writingMode = currentMode;
            direction = currentDir;
            result = control.shapeControlText(label, fontSize, weight, lineHeightRatio, 0f);
            valid = true;
            return result;
        }
    }
}
