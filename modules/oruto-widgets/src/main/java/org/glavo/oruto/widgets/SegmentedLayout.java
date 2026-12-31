package org.glavo.oruto.widgets;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared intrinsic measurement, cell-width allocation, padding-safe clipping, and ellipsis caching
/// across all {@link SegmentedControlWidget} theme skins.
@NotNullByDefault
public final class SegmentedLayout {
    /// Threshold controlling when {@link SegmentSizing#AUTO} keeps equal widths for balanced label sets.
    private static final float AUTO_EQUAL_BALANCE_RATIO = 1.25f;

    /// Static utility namespace only.
    private SegmentedLayout() {}

    /// Computes total natural inline span including {@code 2 * trayInset}.
    public static float naturalInline(float[] naturalSpans, float trayInset, SegmentSizing sizing,
                                      boolean minIntrinsic) {
        Objects.requireNonNull(naturalSpans, "naturalSpans");
        Objects.requireNonNull(sizing, "sizing");
        int n = naturalSpans.length;
        if (n == 0) return 2f * trayInset;
        float maxNatural = 0f;
        float sumNatural = 0f;
        for (float span : naturalSpans) {
            float safe = Math.max(0f, span);
            maxNatural = Math.max(maxNatural, safe);
            sumNatural += safe;
        }
        float equalTotal = n * maxNatural + 2f * trayInset;
        float proportionalTotal = sumNatural + 2f * trayInset;
        return switch (sizing) {
            case EQUAL -> equalTotal;
            case PROPORTIONAL -> proportionalTotal;
            case AUTO -> {
                if (minIntrinsic) yield proportionalTotal;
                float mean = sumNatural / n;
                yield maxNatural <= AUTO_EQUAL_BALANCE_RATIO * mean ? equalTotal : proportionalTotal;
            }
        };
    }

    /// Computes preferred inline extent respecting {@code fullWidth} when the constraint is finite.
    public static float preferredSpan(float[] naturalSpans, float trayInset, SegmentSizing sizing,
                                      boolean fullWidth, float availableInline) {
        if (fullWidth && Float.isFinite(availableInline)) {
            return availableInline;
        }
        return naturalInline(naturalSpans, trayInset, sizing, false);
    }

    /// Solves contiguous inline cell widths partitioning {@code innerAvailable} without gaps or overlaps.
    public static float[] solveCellWidths(float[] naturalSpans, float innerAvailable, SegmentSizing sizing) {
        Objects.requireNonNull(naturalSpans, "naturalSpans");
        Objects.requireNonNull(sizing, "sizing");
        int n = naturalSpans.length;
        float[] widths = new float[n];
        if (n == 0) return widths;
        float inner = Math.max(0f, innerAvailable);
        float maxNatural = 0f;
        float sumNatural = 0f;
        for (float span : naturalSpans) {
            float safe = Math.max(0f, span);
            maxNatural = Math.max(maxNatural, safe);
            sumNatural += safe;
        }
        boolean useEqual = sizing == SegmentSizing.EQUAL
                || (sizing == SegmentSizing.AUTO && inner + 1e-3f >= n * maxNatural);
        if (useEqual) {
            float each = inner / n;
            Arrays.fill(widths, each);
            return widths;
        }
        if (inner >= sumNatural) {
            // Distribute surplus evenly per segment so breathing room stays visually uniform.
            float extra = (inner - sumNatural) / n;
            for (int i = 0; i < n; i++) {
                widths[i] = Math.max(0f, naturalSpans[i]) + extra;
            }
        } else if (sumNatural > 0f) {
            float scale = inner / sumNatural;
            for (int i = 0; i < n; i++) {
                widths[i] = Math.max(0f, naturalSpans[i]) * scale;
            }
        } else {
            Arrays.fill(widths, inner / n);
        }
        return widths;
    }

    /// Computes physical cell rectangles in logical inline order (honoring LTR, RTL, VERTICAL_RL, VERTICAL_LR).
    public static Rect[] cellRects(ThemedControl<?> c, Rect box, float trayInset,
                                   float[] naturalSpans, SegmentSizing sizing) {
        Objects.requireNonNull(c, "c");
        Objects.requireNonNull(box, "box");
        var innerBox = trayInset > 0f ? box.inset(trayInset, trayInset) : box;
        float[] widths = solveCellWidths(naturalSpans, SkinDrawing.length(c, innerBox), sizing);
        var rects = new Rect[widths.length];
        float thickness = SkinDrawing.thickness(c, innerBox);
        float offset = 0f;
        for (int i = 0; i < widths.length; i++) {
            rects[i] = SkinDrawing.slot(c, innerBox, offset, widths[i], thickness);
            offset += widths[i];
        }
        return rects;
    }

    /// Computes safe horizontal inline padding clamped for very narrow cells.
    public static float effectiveInlinePad(float cellLength, float minInlinePad) {
        return Math.min(Math.max(0f, minInlinePad), Math.max(0f, cellLength) * 0.2f);
    }

    /// Computes the maximum inline advance available for a segment's label after reserving padding and icon.
    public static float availableLabelSpan(float cellLength, float minInlinePad,
                                           boolean hasIcon, float iconEdge, float iconGap) {
        float effectivePad = effectiveInlinePad(cellLength, minInlinePad);
        float innerSpan = Math.max(0f, cellLength - 2f * effectivePad);
        float reservedIcon = hasIcon ? iconEdge + iconGap : 0f;
        return Math.max(0f, innerSpan - reservedIcon);
    }

    /// Paints a segment's leading icon and label inside an inline-padded clip rect with safe ellipsis fallback.
    public static void paintCellContent(ThemedControl<?> c, Canvas canvas, Rect cell,
                                        @Nullable TextLayoutResult fullLabel,
                                        @Nullable TextLayoutResult ellipsizedLabel,
                                        float minInlinePad, @Nullable StandardIcon leading,
                                        float iconEdge, float iconGap, float iconStroke, Color ink) {
        paintCellContent(c, canvas, cell, fullLabel, ellipsizedLabel, minInlinePad,
                leading != null,
                (clip, iconRect, color) -> {
                    if (leading != null) {
                        VectorIcons.paint(clip, leading, iconRect, color, iconStroke);
                    }
                },
                iconEdge, iconGap, ink);
    }

    /// Callback painting a leading visual icon or checkmark inside its allocated slot.
    @FunctionalInterface
    @NotNullByDefault
    public interface IconPainter {
        /// Paints the icon inside {@code iconBounds} using {@code ink}.
        void paint(Canvas canvas, Rect iconBounds, Color ink);
    }

    /// Paints a segment's custom leading visual and label inside an inline-padded clip rect with ellipsis fallback.
    public static void paintCellContent(ThemedControl<?> c, Canvas canvas, Rect cell,
                                        @Nullable TextLayoutResult fullLabel,
                                        @Nullable TextLayoutResult ellipsizedLabel,
                                        float minInlinePad, boolean hasIcon, IconPainter iconPainter,
                                        float iconEdge, float iconGap, Color ink) {
        if (cell.isEmpty()) return;
        float cellLen = SkinDrawing.length(c, cell);
        float effectivePad = effectiveInlinePad(cellLen, minInlinePad);
        float innerSpan = Math.max(0f, cellLen - 2f * effectivePad);
        boolean hasLabel = fullLabel != null || ellipsizedLabel != null;
        float maxLabelSpan = availableLabelSpan(cellLen, minInlinePad, hasIcon, iconEdge, hasLabel ? iconGap : 0f);

        @Nullable TextLayoutResult activeLabel;
        if (fullLabel != null && SkinDrawing.advance(c, fullLabel, "") <= maxLabelSpan + 0.5f) {
            activeLabel = fullLabel;
        } else if (ellipsizedLabel != null) {
            activeLabel = ellipsizedLabel;
        } else {
            activeLabel = fullLabel;
        }

        float labelAdvance = activeLabel == null ? 0f : SkinDrawing.advance(c, activeLabel, "");
        float iconReserved = hasIcon ? iconEdge + (activeLabel != null ? iconGap : 0f) : 0f;
        float totalContent = iconReserved + labelAdvance;
        float start = Math.max(effectivePad, (cellLen - totalContent) * 0.5f);
        Rect clipRect = SkinDrawing.slot(c, cell, effectivePad, innerSpan, SkinDrawing.thickness(c, cell));
        canvas.withClip(clipRect, clip -> {
            if (hasIcon) {
                iconPainter.paint(clip, SkinDrawing.slot(c, cell, start, iconEdge, iconEdge), ink);
            }
            if (activeLabel != null) {
                SkinDrawing.text(c, clip, cell, start + (hasIcon ? iconEdge + iconGap : 0f), activeLabel, ink);
            }
        });
    }

    /// Per-skin cache storing ellipsized single-line layouts keyed by segment width and text environment.
    @NotNullByDefault
    public static final class LabelCache {
        /// Last maximum label spans used to shape cached ellipsized entries.
        private float[] cachedMaxSpans = new float[0];
        /// Cached ellipsized text layouts aligned with option indices.
        private @Nullable TextLayoutResult[] cachedLayouts = new TextLayoutResult[0];
        /// Last font size used to validate cache entries.
        private float lastFontSize = Float.NaN;
        /// Last OS text scale used to validate cache entries.
        private float lastTextScale = Float.NaN;
        /// Last font weight used to validate cache entries.
        private int lastWeight = -1;
        /// Last writing mode used to validate cache entries.
        private @Nullable WritingMode lastMode;
        /// Last text direction used to validate cache entries.
        private @Nullable TextDirection lastDirection;
        /// Last locale used to validate cache entries.
        private @Nullable Locale lastLocale;

        /// Creates an empty label cache.
        public LabelCache() {}

        /// Clears cached ellipsized layouts.
        public void clear() {
            Arrays.fill(cachedMaxSpans, -1f);
            Arrays.fill(cachedLayouts, null);
        }

        /// Ensures cache arrays match {@code count} and invalidates entries if typography environment changed.
        private void sync(ThemedControl<?> c, int count, float fontSize, int weight) {
            var env = c.environment();
            var mode = env.get(Environment.WRITING_MODE);
            var direction = env.get(Environment.TEXT_DIRECTION);
            var locale = env.get(Environment.LOCALE);
            float textScale = env.get(Environment.TEXT_SCALE);
            if (cachedLayouts.length != count) {
                cachedMaxSpans = new float[count];
                cachedLayouts = new TextLayoutResult[count];
                Arrays.fill(cachedMaxSpans, -1f);
            }
            if (Float.compare(lastFontSize, fontSize) != 0
                    || Float.compare(lastTextScale, textScale) != 0
                    || lastWeight != weight
                    || lastMode != mode
                    || lastDirection != direction
                    || !Objects.equals(lastLocale, locale)) {
                lastFontSize = fontSize;
                lastTextScale = textScale;
                lastWeight = weight;
                lastMode = mode;
                lastDirection = direction;
                lastLocale = locale;
                Arrays.fill(cachedMaxSpans, -1f);
                Arrays.fill(cachedLayouts, null);
            }
        }

        /// Returns a cached ellipsized layout when {@code fullLabel} exceeds {@code maxLabelSpan}, or `null` if it fits.
        public @Nullable TextLayoutResult getOrShape(ThemedControl<?> c, int count, int index, String text,
                                                     @Nullable TextLayoutResult fullLabel,
                                                     int weight, float fontSize, float maxLabelSpan) {
            return getOrShape(c, count, index, text, fullLabel, weight, fontSize, 1.2f, 0f, maxLabelSpan);
        }

        /// Returns a cached ellipsized layout with explicit line-height and letter-spacing when needed.
        public @Nullable TextLayoutResult getOrShape(ThemedControl<?> c, int count, int index, String text,
                                                     @Nullable TextLayoutResult fullLabel,
                                                     int weight, float fontSize,
                                                     float lineHeightMultiplier, float letterSpacing,
                                                     float maxLabelSpan) {
            if (text.isEmpty() || fullLabel == null) return null;
            if (SkinDrawing.advance(c, fullLabel, text) <= maxLabelSpan + 0.5f) return null;
            sync(c, count, fontSize, weight);
            float clamped = Math.max(0f, maxLabelSpan);
            if (cachedLayouts[index] != null && Math.abs(cachedMaxSpans[index] - clamped) <= 0.25f) {
                return cachedLayouts[index];
            }
            var mode = c.environment().get(Environment.WRITING_MODE);
            @Nullable var shaped = c.shapeEllipsizedText(
                    text, weight, mode, fontSize, clamped, lineHeightMultiplier, letterSpacing);
            cachedMaxSpans[index] = clamped;
            cachedLayouts[index] = shaped;
            return shaped;
        }
    }
}
