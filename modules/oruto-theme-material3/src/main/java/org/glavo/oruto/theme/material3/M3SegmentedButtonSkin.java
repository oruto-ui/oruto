package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 continuous pill-outlined segmented button strip with leading selected checkmark.
@NotNullByDefault
final class M3SegmentedButtonSkin<T> implements ControlSkin<SegmentedControl<T>> {
    /// Cached option labels aligned with `c.options()`.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Equalizes segment widths to the widest label (plus optional leading checkmark space).
    @Override
    public LayoutMetrics measure(SegmentedControl<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        float longest = 0f;
        for (var option : c.options()) {
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var shaped = label(c, title, c.size(), 500);
            captions.add(shaped);
            longest = Math.max(longest, advance(c, shaped, title) + 18f);
        }
        float available = c.isVerticalWriting() ? limits.maxHeight() : limits.maxWidth();
        float total = c.isFullWidth() && Float.isFinite(available)
                ? available : (longest + 24f) * Math.max(1, captions.size());
        return measureBox(c, limits, total, height(c.theme(), c.size()));
    }

    /// Computes physical bounds for segment `i`.
    private Rect cell(SegmentedControl<T> c, Rect box, int i) {
        float w = length(c, box) / Math.max(1, c.options().size());
        return slot(c, box, w * i, w, thickness(c, box));
    }

    /// Projects each segment as an independent accessible radio sub-part.
    @Override
    public @Unmodifiable List<SubPart> subParts(SegmentedControl<T> c, Rect box) {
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
    public void paint(SegmentedControl<T> c, Canvas canvas, Rect box, float scale) {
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
                boolean focused = !disabled && c.hasPartPseudoState(part, PseudoState.FOCUSED);
                boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);

                if (selected) {
                    clip.fillRect(seg, Brush.solid(disabled
                            ? withAlpha(colors.onSurface(), 0.12f) : colors.secondaryContainer()));
                }
                var ink = disabled ? withAlpha(colors.onSurface(), 0.38f)
                        : selected ? colors.onSecondaryContainer() : colors.onSurface();
                if (!disabled) {
                    stateLayer(clip, seg, RoundedRect.of(seg, CornerRadii.ZERO), ink, hovered, focused, pressed, null);
                }

                @Nullable var caption = captions.get(i);
                float labelW = advance(c, caption, "");
                float iconEdge = 16f;
                boolean showCheck = selected;
                boolean showIcon = !showCheck && item.icon() != null;
                float totalSpan = labelW + ((showCheck || showIcon) ? iconEdge + (labelW > 0 ? 6f : 0f) : 0f);
                float start = (length(c, seg) - totalSpan) / 2f;
                if (showCheck) {
                    drawCheckmark(clip, slot(c, seg, start, iconEdge, iconEdge), ink, 1.8f);
                } else if (showIcon) {
                    VectorIcons.paint(clip, item.icon(), slot(c, seg, start, iconEdge, iconEdge), ink, 1.6f);
                }
                if (caption != null) {
                    text(c, clip, seg, start + ((showCheck || showIcon) ? iconEdge + 6f : 0f), caption, ink);
                }

                if (i > 0) {
                    if (c.isVerticalWriting()) {
                        clip.fillRect(new Rect(box.x(), seg.y(), box.width(), 1f), Brush.solid(colors.outline()));
                    } else {
                        float divX = c.isRtlHorizontal() ? seg.maxX() : seg.x();
                        clip.fillRect(new Rect(divX, box.y(), 1f, box.height()), Brush.solid(colors.outline()));
                    }
                }
            }
        });
        border(canvas, box, radius, 1f,
                c.isEffectivelyDisabled() ? withAlpha(colors.onSurface(), 0.12f) : colors.outline());
        for (int i = 0; i < captions.size(); i++) {
            focusRing(c, canvas, box, cell(c, box, i), radius, c.part(i), tokens);
        }
    }
}
