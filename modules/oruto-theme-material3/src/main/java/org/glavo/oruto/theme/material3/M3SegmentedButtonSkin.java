package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SegmentedControlSkinLayout;
import org.glavo.oruto.widgets.SegmentedLayout;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 continuous pill-outlined segmented button strip with leading selected checkmark,
/// proportional/auto sizing, and safe ellipsis truncation.
@NotNullByDefault
final class M3SegmentedButtonSkin<T> extends M3InteractiveSkin<SegmentedControlWidget<T>> {
    /// Icon edge length.
    private static final float ICON_EDGE = 18f;
    /// Gap between the icon and caption.
    private static final float ICON_GAP = 8f;
    /// Minimum inline padding.
    private static final float MIN_INLINE_PAD = 8f;
    /// Smallest natural cell width.
    private static final float MIN_CELL_SPAN = 48f;
    /// Retains measured labels and stable segment spans.
    private final SegmentedControlSkinLayout layout =
            new Layout();
    /// Caches single-line ellipsized labels for narrow cells.
    private final SegmentedLayout.LabelCache labelCache = new SegmentedLayout.LabelCache();

    /// Material typography and selection-independent checkmark space.
    @NotNullByDefault
    private static final class Layout extends SegmentedControlSkinLayout {
        /// Uses the entire pill without an inset tray.
        Layout() {
            super(0f);
        }

        /// Uses the Material label role including tracking and line height.
        @Override protected @Nullable TextLayoutResult shape(SegmentedControlWidget<?> c, String title) {
            return label(c, title, tokens(c).typography().labelLarge());
        }

        /// Reserves space for the checkmark even on unselected cells.
        @Override protected float span(SegmentOption<?> option, float advance) {
            if (option.iconOnly()) return MIN_CELL_SPAN;
            return Math.max(MIN_CELL_SPAN, advance + (option.icon() != null ? 46f : 40f));
        }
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

    /// Reports the preferred extent for the requested axis.
    @Override public float intrinsic(SegmentedControlWidget<T> c, IntrinsicKind kind, float crossExtent) {
        return layout.intrinsic(c, kind, height(c.theme(), c.size()));
    }

    /// Measures labels and reserves stable cell widths.
    @Override public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        return layout.measure(c, limits, height(c.theme(), c.size()));
    }

    /// Uses the same option bounds as painting.
    @Override public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
        return layout.subParts(c, box);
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
        var rects = layout.cells(c, box);

        canvas.withClip(outer, clip -> {
            int n = rects.length;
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

                @Nullable var caption = layout.caption(i);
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
        int count = rects.length;
        for (int i = 0; i < count; i++) {
            outerFocusRing(c, canvas, box, rects[i], segmentRadii(c, i, count, radius), c.part(i), tokens);
        }
    }
}
