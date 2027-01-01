package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;
import static org.glavo.oruto.widgets.SliderWidget.*;

/// Modern 2024/2025 Material Design 3 slider with `16dp` outer-rounded track, `6dp` gap, vertical pill handle, and stop dot.
@NotNullByDefault
final class M3SliderSkin extends M3InteractiveSkin<SliderWidget> {
    /// Cache key for formatted value pill labels across shared slider instances.
    private record BubbleKey(String text, float size, int weight, WritingMode mode,
                             @Nullable org.glavo.oruto.text.FontFallbackChain fonts, long revision,
                             java.util.Locale locale) {}
    /// Bounded LRU cache for value bubble layouts.
    private final java.util.LinkedHashMap<BubbleKey, org.glavo.oruto.text.TextLayoutResult> bubbleCache =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<BubbleKey, org.glavo.oruto.text.TextLayoutResult> eldest) {
                    return size() > 32;
                }
            };

    /// The value overlay never changes the resting track height; explicit Expressive track tiers scale block extent.
    @Override
    public LayoutMetrics measure(SliderWidget c, LayoutContext cx, BoxConstraints limits) {
        @Nullable M3SliderTrackSize trackSize = M3Styles.sliderTrackSize(c);
        float block = trackSize != null ? trackSize.handleHeight() : 44f;
        return measureBox(c, limits, 200f, block);
    }

    /// Computes physical corner radii for a horizontal or vertical track segment given logical start/end radii.
    private static CornerRadii segmentRadii(SliderWidget c, boolean vertical, float startR, float endR) {
        if (vertical) {
            return new CornerRadii(endR, endR, startR, startR);
        }
        return c.isRtlHorizontal()
                ? new CornerRadii(endR, startR, startR, endR)
                : new CornerRadii(startR, endR, endR, startR);
    }

    /// Paints the gapped active/inactive track segments, optional centered origin fill, inset icon, handle, and bubble.
    @Override
    public void paint(SliderWidget c, Canvas canvas, Rect bounds, float scale) {
        if (bounds.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean vertical = c.isVerticalWriting();
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        var box = bounds;
        float pad = Math.min(10f, length(c, box) / 2f);
        float span = Math.max(0f, length(c, box) - 2f * pad);
        double range = Math.max(1e-9, c.max() - c.min());
        float t = (float) Math.clamp((c.value() - c.min()) / range, 0.0, 1.0);
        boolean centered = c.isCentered();
        float t0 = centered ? (float) Math.clamp((c.origin() - c.min()) / range, 0.0, 1.0) : 0f;
        float at = pad + (vertical ? 1f - t : t) * span;
        float at0 = pad + (vertical ? 1f - t0 : t0) * span;

        @Nullable M3SliderTrackSize trackSize = M3Styles.sliderTrackSize(c);
        float trackThickness = trackSize != null
                ? Math.min(trackSize.thickness(), Math.max(8f, thickness(c, box)))
                : Math.min(16f, Math.max(8f, thickness(c, box) * 0.45f));
        float outerR = trackSize != null
                ? Math.min(trackSize.outerCornerRadius(), trackThickness * 0.5f)
                : trackThickness * 0.5f;
        float gap = 6f;
        boolean pressed = !disabled && (c.hasPseudoState(PseudoState.PRESSED) || c.isDragging());
        boolean focusVisible = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean edited = !disabled && c.hasPseudoState(PseudoState.EDITED);
        float handleW = feedback.spring("width").animateTo(c, pressed || focusVisible || edited ? 2f : 4f,
                tokens.motion().fastSpatial());
        float targetHandleH = trackSize != null ? trackSize.handleHeight() : 44f;
        float handleH = Math.min(targetHandleH, Math.max(20f, thickness(c, box)));
        float halfGap = handleW * 0.5f + gap;

        var activeColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.primary();
        var inactiveColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer();
        var activeDot = disabled ? withAlpha(colors.inverseOnSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onPrimary();
        var inactiveDot = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSecondaryContainer();

        var fullTrack = slot(c, box, pad, span, trackThickness);
        var fullRailShape = c.partShape(TRACK, rounded(fullTrack, outerR));
        boolean customTrackBg = c.hasPartStyle(TRACK, org.glavo.oruto.core.style.StyleKey.BACKGROUND);
        // Paint full inactive rail first so PartId TRACK overrides remain visible even at 100%.
        if (customTrackBg) {
            canvas.fillRoundedRect(fullRailShape, c.partBrush(TRACK, inactiveColor));
        }

        float activeStart = 0f;
        float activeSpan = 0f;
        if (centered) {
            float gapLow = at - halfGap;
            float gapHigh = at + halfGap;
            float railEnd = pad + span;
            float originR = Math.min(outerR, trackThickness * 0.5f);
            if (!customTrackBg) {
                float lowInactiveEnd = Math.min(at0, gapLow);
                if (at >= at0) {
                    if (lowInactiveEnd > pad) {
                        var rect = slot(c, box, pad, lowInactiveEnd - pad, trackThickness);
                        var radii = vertical ? new CornerRadii(2f, 2f, outerR, outerR)
                                : segmentRadii(c, false, outerR, 2f);
                        canvas.fillRoundedRect(RoundedRect.of(rect, radii), c.partBrush(TRACK, inactiveColor));
                    }
                    float highInactiveStart = Math.max(gapHigh, pad);
                    if (railEnd > highInactiveStart) {
                        var rect = slot(c, box, highInactiveStart, railEnd - highInactiveStart, trackThickness);
                        var radii = vertical ? new CornerRadii(outerR, outerR, 2f, 2f)
                                : segmentRadii(c, false, 2f, outerR);
                        canvas.fillRoundedRect(RoundedRect.of(rect, radii), c.partBrush(TRACK, inactiveColor));
                    }
                } else {
                    if (gapLow > pad) {
                        var rect = slot(c, box, pad, gapLow - pad, trackThickness);
                        var radii = vertical ? new CornerRadii(2f, 2f, outerR, outerR)
                                : segmentRadii(c, false, outerR, 2f);
                        canvas.fillRoundedRect(RoundedRect.of(rect, radii), c.partBrush(TRACK, inactiveColor));
                    }
                    float highInactiveStart = Math.max(at0, gapHigh);
                    if (railEnd > highInactiveStart) {
                        var rect = slot(c, box, highInactiveStart, railEnd - highInactiveStart, trackThickness);
                        var radii = vertical ? new CornerRadii(outerR, outerR, 2f, 2f)
                                : segmentRadii(c, false, 2f, outerR);
                        canvas.fillRoundedRect(RoundedRect.of(rect, radii), c.partBrush(TRACK, inactiveColor));
                    }
                }
            }
            if (at >= at0) {
                activeStart = at0;
                activeSpan = Math.max(0f, gapLow - at0);
                if (activeSpan > 0f) {
                    var activeRect = slot(c, box, activeStart, activeSpan, trackThickness);
                    var activeRadii = vertical ? new CornerRadii(2f, 2f, originR, originR)
                            : segmentRadii(c, false, originR, 2f);
                    canvas.fillRoundedRect(c.partShape(INDICATOR, RoundedRect.of(activeRect, activeRadii)),
                            c.partBrush(INDICATOR, activeColor));
                }
            } else {
                activeStart = Math.max(pad, gapHigh);
                activeSpan = Math.max(0f, at0 - activeStart);
                if (activeSpan > 0f) {
                    var activeRect = slot(c, box, activeStart, activeSpan, trackThickness);
                    var activeRadii = vertical ? new CornerRadii(originR, originR, 2f, 2f)
                            : segmentRadii(c, false, 2f, originR);
                    canvas.fillRoundedRect(c.partShape(INDICATOR, RoundedRect.of(activeRect, activeRadii)),
                            c.partBrush(INDICATOR, activeColor));
                }
            }
        } else {
            // Inactive segment after the handle gap.
            float inactiveStart = vertical ? pad : at + halfGap;
            float inactiveSpan = vertical ? Math.max(0f, at - halfGap - pad)
                    : Math.max(0f, pad + span - inactiveStart);
            if (inactiveSpan > 0f && !customTrackBg) {
                var inactiveRect = slot(c, box, inactiveStart, inactiveSpan, trackThickness);
                var inactiveRadii = segmentRadii(c, vertical, 2f, outerR);
                canvas.fillRoundedRect(RoundedRect.of(inactiveRect, inactiveRadii), c.partBrush(TRACK, inactiveColor));
            }

            // Active segment before the handle gap.
            activeStart = vertical ? at + halfGap : pad;
            activeSpan = vertical ? Math.max(0f, pad + span - activeStart)
                    : Math.max(0f, at - halfGap - pad);
            if (activeSpan > 0f) {
                var activeRect = slot(c, box, activeStart, activeSpan, trackThickness);
                var activeRadii = segmentRadii(c, vertical, outerR, 2f);
                canvas.fillRoundedRect(c.partShape(INDICATOR, RoundedRect.of(activeRect, activeRadii)),
                        c.partBrush(INDICATOR, activeColor));
            }
        }
        c.paintPartBorder(TRACK, canvas, fullRailShape, 0f, colors.outline());

        // Optional Expressive inset icon for tracks >= 24dp.
        @Nullable StandardIcon insetIcon = M3Styles.sliderInsetIcon(c);
        if (insetIcon != null && trackThickness >= 24f) {
            float iconSize = trackSize != null && trackSize.iconSize() > 0f
                    ? Math.min(trackSize.iconSize(), trackThickness - 6f)
                    : (trackThickness >= 56f ? 24f : trackThickness >= 40f ? 20f : 18f);
            float minForActive = iconSize + 24f;
            boolean insideActive = activeSpan >= minForActive;
            float iconOffset;
            if (insideActive) {
                iconOffset = vertical
                        ? activeStart + activeSpan - 12f - iconSize
                        : activeStart + 12f;
            } else {
                // Place inside the inactive region with automatic onSecondaryContainer contrast.
                if (centered) {
                    iconOffset = t >= t0 ? pad + 12f : pad + span - 12f - iconSize;
                } else {
                    float inactStart = vertical ? pad : at + halfGap;
                    float inactSpan = vertical ? Math.max(0f, at - halfGap - pad)
                            : Math.max(0f, pad + span - inactStart);
                    iconOffset = inactSpan >= minForActive
                            ? (vertical ? inactStart + inactSpan - 12f - iconSize : inactStart + 12f)
                            : pad + 12f;
                }
            }
            var iconRect = slot(c, box, iconOffset, iconSize, iconSize);
            if (!iconRect.isEmpty()) {
                VectorIcons.paint(canvas, insetIcon, iconRect, insideActive ? activeDot : inactiveDot, 1.8f);
            }
        }

        double count = c.showTicks() && c.step() > 0 ? (c.max() - c.min()) / c.step() : 0.0;
        boolean hasTicks = count > 0.0 && count <= 24.0;
        if (hasTicks) {
            float tickSpan = Math.max(0f, span - 12f);
            for (int i = 0; i <= count; i++) {
                float f = (float) (i / count);
                float tickAt = (pad + 6f) + tickSpan * (vertical ? 1f - f : f);
                if (Math.abs(tickAt - at) <= halfGap) continue;
                var tick = slot(c, box, tickAt, 0f, 0f);
                boolean inActive = centered
                        ? (f >= Math.min(t0, t) && f <= Math.max(t0, t))
                        : (f <= t);
                canvas.fillCircle(tick.centerX(), tick.centerY(), 2f,
                        Brush.solid(inActive ? activeDot : inactiveDot));
            }
        } else {
            if (centered && Math.abs(at - at0) > halfGap) {
                var centerPos = slot(c, box, at0, 0f, 0f);
                canvas.fillCircle(centerPos.centerX(), centerPos.centerY(), 2f, Brush.solid(inactiveDot));
            }
            // End stop indicator dot (omitted when discrete tick stops are rendered).
            float stopAt = vertical ? pad + 6f : pad + span - 6f;
            if (Math.abs(at - stopAt) > halfGap) {
                var stopPos = slot(c, box, stopAt, 0f, 0f);
                canvas.fillCircle(stopPos.centerX(), stopPos.centerY(), 2f,
                        Brush.solid(t >= 1f ? activeDot : inactiveDot));
            }
        }

        // Vertical pill handle.
        var handle = slot(c, box, at - handleW / 2f, handleW, handleH);
        var thumbShape = c.partShape(THUMB, rounded(handle, handleW / 2f));
        canvas.fillRoundedRect(thumbShape, c.partBrush(THUMB, activeColor));
        outerFocusRing(c, canvas, box, handle.outset(4f, 2f), handleW / 2f + 4f, null, tokens);

        boolean visible = c.showValueBubble() && !disabled && (pressed || focusVisible || edited);
        float pop = feedback.spring("bubble").animateTo(c, visible ? 1f : 0f, tokens.motion().fastSpatial());
        if (pop <= 0f) return;
        var env = c.environment();
        var role = tokens.typography().labelLarge();
        String formatted = c.formattedValue();
        @Nullable var fonts = env.containsLocal(Environment.FONTS) ? env.get(Environment.FONTS) : null;
        long rev = env.containsLocal(Environment.FONT_MANAGER) ? env.get(Environment.FONT_MANAGER).revision() : 0L;
        var mode = env.get(Environment.WRITING_MODE);
        var loc = env.get(Environment.LOCALE);
        var key = new BubbleKey(formatted, role.fontSize(), role.fontWeight(), mode, fonts, rev, loc);
        @Nullable var text = bubbleCache.get(key);
        if (text == null) {
            text = label(c, formatted, role);
            if (text != null) bubbleCache.put(key, text);
        }
        if (text == null) return;
        var shapedBubble = text;
        float inline = Math.max(48f, Math.min(length(c, bounds), advance(c, text, "") + 24f));
        float block = 44f;
        float offset = Math.clamp(at - inline / 2f, 0f, Math.max(0f, length(c, bounds) - inline));
        var anchor = slot(c, box, offset, inline, block);
        float distance = handleH / 2f + 4f + block / 2f;
        var pill = vertical
                ? new Rect(anchor.x() + (reverse ? distance : -distance), anchor.y(), block, inline)
                : new Rect(anchor.x(), anchor.y() - distance, inline, block);
        var transform = Affine.translate(pill.centerX(), pill.centerY()).multiply(Affine.scale(pop, pop))
                .multiply(Affine.translate(-pill.centerX(), -pill.centerY()));
        var bubbleShape = c.partShape(VALUE_BUBBLE, rounded(pill, block / 2f));
        canvas.withTransform(transform, layer -> {
            layer.fillRoundedRect(bubbleShape, c.partBrush(VALUE_BUBBLE, colors.inverseSurface()));
            layer.withClip(bubbleShape, clip -> centered(clip, pill, shapedBubble,
                    c.partInk(VALUE_BUBBLE, colors.inverseOnSurface())));
        });
    }
}
