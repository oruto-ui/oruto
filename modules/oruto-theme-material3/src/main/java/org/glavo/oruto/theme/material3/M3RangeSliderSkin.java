package org.glavo.oruto.theme.material3;

import java.math.BigDecimal;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.RangeSliderSkinLayout;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.core.control.RangeSlider.*;
import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Modern 2024/2025 Material Design 3 range slider with dual vertical pill handles, track gaps, and stop dots.
@NotNullByDefault
final class M3RangeSliderSkin extends M3InteractiveSkin<RangeSlider> implements RangeSliderSkinLayout {
    /// Cache key for formatted endpoint pill labels across shared range slider instances.
    private record BubbleKey(String text, float size, int weight,
                             org.glavo.oruto.text.FontFallbackChain fonts, long revision, java.util.Locale locale) {}
    /// Bounded LRU cache for endpoint bubble layouts.
    private final java.util.LinkedHashMap<BubbleKey, org.glavo.oruto.text.TextLayoutResult> bubbleCache =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<BubbleKey, org.glavo.oruto.text.TextLayoutResult> eldest) {
                    return size() > 32;
                }
            };

    /// Makes room for the vertical pill handles.
    @Override public Size preferredSize() {
        return new Size(200f, 44f);
    }

    /// Uses tall touch targets centered on a thick Material track, honoring Expressive track size presets.
    @Override public Geometry geometry(RangeSlider c, Rect area) {
        float width = Math.min(20f, Math.min(area.height(), area.width()));
        @Nullable M3SliderTrackSize trackSize = M3Styles.sliderTrackSize(c);
        float trackHeight = trackSize != null
                ? Math.min(area.height(), trackSize.thickness())
                : Math.clamp(area.height() * 0.45f, 8f, 16f);
        float handleHeight = trackSize != null
                ? Math.min(area.height(), trackSize.handleHeight())
                : Math.min(44f, area.height());
        return RangeSliderSkinLayout.geometry(c, area, width, handleHeight, trackHeight);
    }

    /// Paints the track and both handles using the hit-test geometry.
    @Override
    public void paint(RangeSlider c, Canvas canvas, Rect area, float scale) {
        if (area.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        var geometry = geometry(c, area);
        var rail = geometry.track();
        var low = geometry.lower();
        var high = geometry.upper();
        int lowMask = c.partPseudoStateMask(LOWER_THUMB);
        int highMask = c.partPseudoStateMask(UPPER_THUMB);
        boolean disabled = SkinDrawing.isEffectivelyDisabled(c);
        boolean lowDisabled = disabled || c.isPartDisabled(LOWER_THUMB)
                || (lowMask & PseudoState.DISABLED.mask()) != 0;
        boolean highDisabled = disabled || c.isPartDisabled(UPPER_THUMB)
                || (highMask & PseudoState.DISABLED.mask()) != 0;
        boolean rtl = RangeSliderSkinLayout.isRtl(c);

        Color activeColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.primary();
        Color trackColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer();
        Color activeDot = disabled ? withAlpha(colors.inverseOnSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onPrimary();
        Color inactiveDot = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSecondaryContainer();
        @Nullable M3SliderTrackSize trackSize = M3Styles.sliderTrackSize(c);
        float r = trackSize != null
                ? Math.min(trackSize.outerCornerRadius(), rail.height() * 0.5f)
                : rail.height() / 2f;
        float gap = 6f;
        float lowW = width(c, LOWER_THUMB, lowMask);
        float highW = width(c, UPPER_THUMB, highMask);
        Rect leftThumb = rtl ? high : low;
        Rect rightThumb = rtl ? low : high;
        float leftW = rtl ? highW : lowW;
        float rightW = rtl ? lowW : highW;

        var trackRadii = c.partPresented(TRACK, StyleKey.CORNER_RADII, CornerRadii.all(r));
        var trackShape = RoundedRect.of(rail, trackRadii);
        if (c.hasPartStyle(TRACK, StyleKey.BACKGROUND)) {
            canvas.fillRoundedRect(trackShape, c.partBrush(TRACK, trackColor));
        } else {
            float leftEnd = leftThumb.centerX() - gap - leftW / 2f;
            if (leftEnd > rail.x()) {
                canvas.fillRoundedRect(RoundedRect.of(new Rect(rail.x(), rail.y(), leftEnd - rail.x(), rail.height()),
                        new CornerRadii(r, 2f, 2f, r)), Brush.solid(trackColor));
            }
            float rightStart = rightThumb.centerX() + gap + rightW / 2f;
            if (rail.maxX() > rightStart) {
                canvas.fillRoundedRect(RoundedRect.of(new Rect(rightStart, rail.y(), rail.maxX() - rightStart, rail.height()),
                        new CornerRadii(2f, r, r, 2f)), Brush.solid(trackColor));
            }
        }

        float activeStart = leftThumb.centerX() + gap + leftW / 2f;
        float activeEnd = rightThumb.centerX() - gap - rightW / 2f;
        if (activeEnd > activeStart) {
            var activeRadii = c.partPresented(INDICATOR, StyleKey.CORNER_RADII, CornerRadii.all(2f));
            canvas.fillRoundedRect(RoundedRect.of(new Rect(activeStart, rail.y(), activeEnd - activeStart, rail.height()),
                    activeRadii), c.partBrush(INDICATOR, activeColor));
        }
        if (c.partBorderWidth(TRACK, 0f) > 0f) {
            c.paintPartBorder(TRACK, canvas, trackShape, 0f, colors.outline());
        }

        // Optional Expressive inset icon for range tracks >= 24dp.
        @Nullable StandardIcon insetIcon = M3Styles.sliderInsetIcon(c);
        if (insetIcon != null && rail.height() >= 24f) {
            float iconSize = trackSize != null && trackSize.iconSize() > 0f
                    ? Math.min(trackSize.iconSize(), rail.height() - 6f)
                    : (rail.height() >= 56f ? 24f : rail.height() >= 40f ? 20f : 18f);
            float activeSpan = Math.max(0f, activeEnd - activeStart);
            boolean insideActive = activeSpan >= iconSize + 24f;
            float iconX = insideActive ? activeStart + 12f : rail.x() + 12f;
            var iconRect = new Rect(iconX, rail.centerY() - iconSize * 0.5f, iconSize, iconSize);
            VectorIcons.paint(canvas, insetIcon, iconRect, insideActive ? activeDot : inactiveDot, 1.8f);
        }

        double count = (c.max() - c.min()) / c.step();
        boolean hasTicks = count > 0.0 && count <= 24.0;
        float innerStart = rail.x() + 6f;
        float innerSpan = Math.max(0f, rail.width() - 12f);
        for (int i = 0; i <= (hasTicks ? count : 1); i++) {
            float x = hasTicks ? innerStart + innerSpan * (float) (i / count)
                    : i == 0 ? innerStart : innerStart + innerSpan;
            if (Math.abs(x - leftThumb.centerX()) <= gap + leftW / 2f
                    || Math.abs(x - rightThumb.centerX()) <= gap + rightW / 2f) continue;
            boolean inside = x > leftThumb.centerX() && x < rightThumb.centerX();
            canvas.fillCircle(x, rail.centerY(), 2f, Brush.solid(inside ? activeDot : inactiveDot));
        }
        // Center stop dot when range spans zero.
        if (!hasTicks && c.min() < 0.0 && c.max() > 0.0) {
            float zeroFrac = (float) (-c.min() / (c.max() - c.min()));
            float zeroX = rail.x() + (rtl ? 1f - zeroFrac : zeroFrac) * rail.width();
            if (Math.abs(zeroX - leftThumb.centerX()) > gap + leftW / 2f
                    && Math.abs(zeroX - rightThumb.centerX()) > gap + rightW / 2f) {
                boolean inside = zeroX > leftThumb.centerX() && zeroX < rightThumb.centerX();
                canvas.fillCircle(zeroX, rail.centerY(), 2f, Brush.solid(inside ? activeDot : inactiveDot));
            }
        }
        paintThumb(c, LOWER_THUMB, lowMask, lowDisabled, activeColor, colors.secondary(), colors.onSurface(),
                area, canvas, low, lowW);
        paintThumb(c, UPPER_THUMB, highMask, highDisabled, activeColor, colors.secondary(), colors.onSurface(),
                area, canvas, high, highW);

        // Show at most one active value bubble at a time, preferring pressed/edited over focused.
        int activeMask = PseudoState.PRESSED.mask() | PseudoState.EDITED.mask();
        boolean showLow = !lowDisabled && (lowMask & (activeMask | PseudoState.FOCUS_VISIBLE.mask())) != 0;
        boolean showHigh = !highDisabled && (highMask & (activeMask | PseudoState.FOCUS_VISIBLE.mask())) != 0;
        if (showLow && showHigh) {
            boolean lowEngaged = (lowMask & activeMask) != 0;
            boolean highEngaged = (highMask & activeMask) != 0;
            if (highEngaged && !lowEngaged) showLow = false;
            else showHigh = false;
        }
        bubble(c, canvas, area, low, showLow, c.lower(), "low");
        bubble(c, canvas, area, high, showHigh, c.upper(), "high");
    }

    /// Paints one vertical pill handle honoring part opacity, background, border, and focus/edit rings.
    private static void paintThumb(RangeSlider c, PartId part, int state, boolean disabled,
                                   Color accent, Color focusColor, Color onSurface, Rect clip,
                                   Canvas canvas, Rect slot, float w) {
        @Nullable Float opacity = c.partPresentedOrNull(part, StyleKey.OPACITY);
        if (opacity == null || opacity >= 1f) {
            drawThumb(c, part, state, disabled, accent, focusColor, onSurface, clip, canvas, slot, w);
        } else if (opacity > 0f) {
            canvas.withOpacity(opacity, layer -> drawThumb(c, part, state, disabled, accent, focusColor, onSurface,
                    clip, layer, slot, w));
        }
    }

    /// Draws the vertical pill handle and outer focus indicator ring.
    private static void drawThumb(RangeSlider c, PartId part, int state, boolean disabled,
                                  Color accent, Color focusColor, Color onSurface, Rect clip,
                                  Canvas canvas, Rect slot, float w) {
        boolean edited = (state & PseudoState.EDITED.mask()) != 0;
        boolean focused = (state & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        var pill = new Rect(slot.centerX() - w / 2f, slot.y(), w, slot.height());
        var shape = RoundedRect.of(pill, CornerRadii.all(w / 2f));
        Color fill = disabled ? withAlpha(onSurface, M3StateLayer.DISABLED_CONTENT_ALPHA) : accent;
        canvas.fillRoundedRect(shape, c.partBrush(part, fill));
        if (c.partBorderWidth(part, 0f) > 0f) {
            c.paintPartBorder(part, canvas, shape, 0f, c.partInk(part, accent));
        }
        if (!disabled && (edited || focused)) {
            float ringWidth = 3f;
            float gap = 2f;
            float room = Math.min(Math.min(pill.x() - clip.x(), clip.maxX() - pill.maxX()),
                    Math.min(pill.y() - clip.y(), clip.maxY() - pill.maxY()));
            float expansion = Math.clamp(room, 0f, ringWidth + gap);
            var outer = pill.outset(expansion, expansion).intersect(clip);
            if (!outer.isEmpty()) {
                border(canvas, outer, Math.min(Math.min(outer.width(), outer.height()) / 2f, w / 2f + expansion),
                        ringWidth, c.partInk(part, focusColor));
            }
        }
    }

    /// Each thumb retains its own press/focus narrowing animation.
    private float width(RangeSlider c, PartId part, int mask) {
        int narrowMask = PseudoState.PRESSED.mask() | PseudoState.FOCUS_VISIBLE.mask() | PseudoState.EDITED.mask();
        return feedback.spring(part).animateTo(c, (mask & narrowMask) != 0 ? 2f : 4f,
                tokens(c).motion().fastSpatial());
    }

    /// Displays the active endpoint above its handle using MD3 `44dp` pill geometry without affecting layout.
    private void bubble(RangeSlider c, Canvas canvas, Rect area, Rect slot, boolean show, double value, String key) {
        var tokens = tokens(c);
        float pop = feedback.spring(key).animateTo(c, show ? 1f : 0f, tokens.motion().fastSpatial());
        if (pop <= 0f || !c.environment().containsLocal(TextWidget.FONTS)) return;
        var env = c.environment();
        var fonts = env.get(TextWidget.FONTS);
        long rev = env.containsLocal(org.glavo.oruto.core.environment.Environment.FONT_MANAGER)
                ? env.get(org.glavo.oruto.core.environment.Environment.FONT_MANAGER).revision() : 0L;
        var loc = env.get(org.glavo.oruto.core.environment.Environment.LOCALE);
        var role = tokens.typography().labelLarge();
        String label = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        var cacheKey = new BubbleKey(label, role.fontSize(), role.fontWeight(), fonts, rev, loc);
        @Nullable var cached = bubbleCache.get(cacheKey);
        if (cached == null) {
            var style = TextStyle.builder(fonts, role.fontSize())
                    .lineHeightMultiplier(role.lineHeight() / role.fontSize())
                    .letterSpacing(role.letterSpacing())
                    .build().withWeight(role.fontWeight());
            var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                    TextDirection.AUTO, TextAlign.START, rev, 1);
            cached = c.runtime().textLayoutEngine().layout(TextParagraph.of(label, style), limits);
            bubbleCache.put(cacheKey, cached);
        }
        var text = cached;
        float w = Math.max(48f, Math.min(area.width(), text.extent().width() + 24f));
        float h = 44f;
        float x = Math.clamp(slot.centerX() - w / 2f, area.x(), Math.max(area.x(), area.maxX() - w));
        var pill = new Rect(x, slot.y() - 4f - h, w, h);
        var transform = Affine.translate(pill.centerX(), pill.centerY()).multiply(Affine.scale(pop, pop))
                .multiply(Affine.translate(-pill.centerX(), -pill.centerY()));
        var colors = tokens.colors();
        var shape = rounded(pill, h / 2f);
        canvas.withTransform(transform, layer -> {
            layer.fillRoundedRect(shape, Brush.solid(colors.inverseSurface()));
            layer.withClip(shape, clip -> centered(clip, pill, text, colors.inverseOnSurface()));
        });
    }
}
