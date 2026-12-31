package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SegmentedLayout;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 continuous pill-outlined segmented button strip with leading selected checkmark,
/// proportional/auto sizing, and safe ellipsis truncation.
@NotNullByDefault
final class M3SegmentedButtonSkin<T> extends M3InteractiveSkin<SegmentedControlWidget<T>> {
    private static final float TRAY_INSET = 0f;
    private static final float ICON_EDGE = 18f;
    private static final float ICON_GAP = 8f;
    private static final float MIN_INLINE_PAD = 8f;
    private static final float MIN_CELL_SPAN = 48f;

    /// Cached option labels aligned with `c.options()`.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();
    /// Per-option natural spans independent of selection state (zero divider jitter).
    private float[] naturalSpans = new float[0];
    /// Cache for single-line ellipsized labels when cells shrink below natural width.
    private final SegmentedLayout.LabelCache labelCache = new SegmentedLayout.LabelCache();

    /// Computes natural spans without reading or mutating cached measure state.
    private static <T> float[] computeNaturalSpans(SegmentedControlWidget<T> c) {
        var role = tokens(c).typography().labelLarge();
        var options = c.options();
        float[] spans = new float[options.size()];
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            if (option.iconOnly()) {
                spans[i] = MIN_CELL_SPAN;
            } else {
                @Nullable var shaped = label(c, option.label(), role);
                float labelAdvance = advance(c, shaped, option.label());
                // Reserve icon+gap+padding symmetrically so selection checkmark never shifts dividers.
                float pad = option.icon() != null ? 46f : 40f;
                spans[i] = Math.max(MIN_CELL_SPAN, labelAdvance + pad);
            }
        }
        return spans;
    }

    /// Returns cached natural spans when valid, or recomputes them if probed before measure.
    private float[] spansFor(SegmentedControlWidget<T> c) {
        return naturalSpans.length == c.options().size() ? naturalSpans : computeNaturalSpans(c);
    }

    @Override
    public float intrinsic(SegmentedControlWidget<T> c, IntrinsicKind kind, float crossExtent) {
        return switch (kind) {
            case MIN_INLINE, MAX_INLINE -> SegmentedLayout.naturalInline(
                    computeNaturalSpans(c), TRAY_INSET, c.sizing(), kind == IntrinsicKind.MIN_INLINE);
            case MIN_BLOCK, MAX_BLOCK -> height(c.theme(), c.size());
        };
    }

    /// Allocates proportional or balanced equal segment widths matching {@link #intrinsic}.
    @Override
    public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        var role = tokens(c).typography().labelLarge();
        var options = c.options();
        float[] spans = new float[options.size()];
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var shaped = label(c, title, role);
            captions.add(shaped);
            if (option.iconOnly()) {
                spans[i] = MIN_CELL_SPAN;
            } else {
                float pad = option.icon() != null ? 46f : 40f;
                spans[i] = Math.max(MIN_CELL_SPAN, advance(c, shaped, title) + pad);
            }
        }
        naturalSpans = spans;
        float available = c.isVerticalWriting() ? limits.maxHeight() : limits.maxWidth();
        float total = SegmentedLayout.preferredSpan(spans, TRAY_INSET, c.sizing(), c.isFullWidth(), available);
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

    /// Projects each segment as an independent accessible radio sub-part.
    @Override
    public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
        var rects = SegmentedLayout.cellRects(c, box, TRAY_INSET, spansFor(c), c.sizing());
        var parts = new ArrayList<SubPart>(rects.length);
        for (int i = 0; i < rects.length; i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), rects[i], !item.disabled(), true,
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
        var role = tokens.typography().labelLarge();
        float lineHeightMultiplier = role.lineHeight() / role.fontSize();
        float radius = thickness(c, box) / 2f;
        var outer = rounded(box, radius);
        var rects = SegmentedLayout.cellRects(c, box, TRAY_INSET, spansFor(c), c.sizing());

        canvas.withClip(outer, clip -> {
            int n = Math.min(captions.size(), rects.length);
            for (int i = 0; i < n; i++) {
                var item = c.options().get(i);
                var part = c.part(i);
                var seg = rects[i];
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
                boolean showCheck = selected && !item.iconOnly();
                boolean showIcon = !showCheck && item.icon() != null;
                boolean hasIcon = showCheck || showIcon;
                boolean hasLabel = !item.iconOnly();
                float maxLabelSpan = SegmentedLayout.availableLabelSpan(
                        length(c, seg), MIN_INLINE_PAD, hasIcon, ICON_EDGE, hasLabel ? ICON_GAP : 0f);
                @Nullable var ellipsized = hasLabel
                        ? labelCache.getOrShape(c, n, i, item.label(), caption,
                                role.fontWeight(), role.fontSize(), lineHeightMultiplier, role.letterSpacing(),
                                maxLabelSpan)
                        : null;
                SegmentedLayout.paintCellContent(c, clip, seg, caption, ellipsized, MIN_INLINE_PAD,
                        hasIcon,
                        (iconCanvas, iconBounds, iconInk) -> {
                            if (showCheck) {
                                drawCheckmark(iconCanvas, iconBounds, iconInk, 1.8f);
                            } else if (item.icon() != null) {
                                VectorIcons.paint(iconCanvas, item.icon(), iconBounds, iconInk, 1.8f);
                            }
                        },
                        ICON_EDGE, ICON_GAP, ink);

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
        int count = Math.min(captions.size(), rects.length);
        for (int i = 0; i < count; i++) {
            outerFocusRing(c, canvas, box, rects[i], segmentRadii(c, i, count, radius), c.part(i), tokens);
        }
    }
}
