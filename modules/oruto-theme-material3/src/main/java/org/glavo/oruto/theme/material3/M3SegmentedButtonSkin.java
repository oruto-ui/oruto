package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 continuous pill-outlined segmented button strip with leading selected checkmark.
@NotNullByDefault
final class M3SegmentedButtonSkin<T> extends M3InteractiveSkin<SegmentedControlWidget<T>> {
    /// Cached option labels aligned with `c.options()`.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Equalizes segment widths to the widest label (reserving 18dp icon + 8dp gap + 12dp pads).
    @Override
    public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        var role = tokens(c).typography().labelLarge();
        float longest = 48f;
        for (var option : c.options()) {
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var shaped = label(c, title, role);
            captions.add(shaped);
            longest = Math.max(longest, advance(c, shaped, title) + 50f);
        }
        float available = c.isVerticalWriting() ? limits.maxHeight() : limits.maxWidth();
        float total = c.isFullWidth() && Float.isFinite(available)
                ? available : longest * Math.max(1, captions.size());
        return measureBox(c, limits, total, height(c.theme(), c.size()));
    }

    /// Computes physical corner radii for segment `i` in LTR, RTL, and vertical orientations.
    private static CornerRadii segmentRadii(SegmentedControlWidget<?> c, int i, int count, float r) {
        if (count <= 1) return CornerRadii.all(r);
        boolean first = i == 0;
        boolean last = i == count - 1;
        if (!first && !last) return CornerRadii.ZERO;
        if (c.isVerticalWriting()) {
            return first ? new CornerRadii(r, r, 0f, 0f) : new CornerRadii(0f, 0f, r, r);
        }
        boolean startLeft = !c.isRtlHorizontal();
        if (first == startLeft) {
            return new CornerRadii(r, 0f, 0f, r);
        }
        return new CornerRadii(0f, r, r, 0f);
    }

    /// Computes physical bounds for segment `i`.
    private Rect cell(SegmentedControlWidget<T> c, Rect box, int i) {
        float w = length(c, box) / Math.max(1, c.options().size());
        return slot(c, box, w * i, w, thickness(c, box));
    }

    /// Projects each segment as an independent accessible radio sub-part.
    @Override
    public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
        var parts = new ArrayList<SubPart>(c.options().size());
        for (int i = 0; i < c.options().size(); i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), cell(c, box, i), !item.disabled(), true,
                    SemanticRole.RADIO, item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }

    /// Paints the continuous pill outline, internal dividers, selected container fill, and checkmark.
    @Override
    public void paint(SegmentedControlWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        float radius = thickness(c, box) / 2f;
        var outer = rounded(box, radius);

        canvas.withClip(outer, clip -> {
            int n = captions.size();
            for (int i = 0; i < n; i++) {
                var item = c.options().get(i);
                var part = c.part(i);
                var seg = cell(c, box, i);
                if (seg.isEmpty()) continue;
                boolean selected = item.value().equals(c.selected());
                boolean disabled = c.isEffectivelyDisabled() || item.disabled();
                boolean hovered = !disabled && c.hasPartPseudoState(part, PseudoState.HOVERED);
                boolean focused = !disabled && c.hasPartPseudoState(part, PseudoState.FOCUS_VISIBLE);
                boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);

                if (selected) {
                    clip.fillRect(seg, Brush.solid(disabled
                            ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                            : colors.secondaryContainer()));
                }
                var ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                        : selected ? colors.onSecondaryContainer() : colors.onSurface();
                if (!disabled) {
                    feedback.paint(c, clip, box, RoundedRect.of(seg, CornerRadii.ZERO), ink, hovered, focused, pressed, part);
                }

                @Nullable var caption = captions.get(i);
                float labelW = advance(c, caption, "");
                float iconEdge = 18f;
                boolean showCheck = selected && !item.iconOnly();
                boolean showIcon = !showCheck && item.icon() != null;
                float totalSpan = labelW + ((showCheck || showIcon) ? iconEdge + (labelW > 0f ? 8f : 0f) : 0f);
                float start = (length(c, seg) - totalSpan) / 2f;
                if (showCheck) {
                    drawCheckmark(clip, slot(c, seg, start, iconEdge, iconEdge), ink, 1.8f);
                } else if (showIcon) {
                    VectorIcons.paint(clip, item.icon(), slot(c, seg, start, iconEdge, iconEdge), ink, 1.8f);
                }
                if (caption != null) {
                    text(c, clip, seg, start + ((showCheck || showIcon) ? iconEdge + 8f : 0f), caption, ink);
                }

                if (i > 0) {
                    var divColor = c.isEffectivelyDisabled()
                            ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                            : colors.outline();
                    if (c.isVerticalWriting()) {
                        clip.fillRect(new Rect(box.x(), seg.y(), box.width(), 1f), Brush.solid(divColor));
                    } else {
                        float divX = c.isRtlHorizontal() ? seg.maxX() : seg.x();
                        clip.fillRect(new Rect(divX, box.y(), 1f, box.height()), Brush.solid(divColor));
                    }
                }
            }
        });
        border(canvas, box, radius, 1f,
                c.isEffectivelyDisabled() ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                        : colors.outline());
        int count = captions.size();
        for (int i = 0; i < count; i++) {
            outerFocusRing(c, canvas, box, cell(c, box, i), segmentRadii(c, i, count, radius), c.part(i), tokens);
        }
    }
}
