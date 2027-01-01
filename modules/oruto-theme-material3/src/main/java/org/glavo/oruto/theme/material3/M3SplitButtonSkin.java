package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.span;

/// Material Design 3 Expressive split-button skin featuring `2dp` separated pill segments
/// with asymmetric inner corners and per-part ripple state layers.
@NotNullByDefault
final class M3SplitButtonSkin extends M3InteractiveSkin<SplitButtonWidget.Bar>
        implements SplitButtonWidget.BarSkin {
    /// Gap between primary and trailing menu segments in dp.
    private static final float GAP = 2f;
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public Color primaryInk(SplitButtonWidget.Bar bar) {
        var colors = tokens(bar).colors();
        var o = bar.owner();
        if (bar.isEffectivelyDisabled()) {
            return withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        }
        if (o.isChecked() || (o.variant() == ControlVariant.ACCENT && o.controlStyle() == ControlStyle.FILL)) {
            return colors.onPrimary();
        }
        if (o.variant() == ControlVariant.NEGATIVE && o.controlStyle() == ControlStyle.FILL) {
            return colors.onError();
        }
        if (o.controlStyle() == ControlStyle.FILL) {
            return o.variant() == ControlVariant.PRIMARY ? colors.onSecondaryContainer() : colors.primary();
        }
        return o.variant() == ControlVariant.NEGATIVE ? colors.error() : colors.primary();
    }

    @Override
    public float primaryCornerRadius(SplitButtonWidget.Bar bar, Rect box) {
        return Math.min(box.width(), box.height()) * 0.5f;
    }

    @Override
    public LayoutMetrics measure(SplitButtonWidget.Bar bar, LayoutContext cx, BoxConstraints limits) {
        var tokens = tokens(bar);
        var o = bar.owner();
        float h = height(bar.theme(), o.size());
        float pad = h >= 48f ? 20f : 16f;
        float menuW = Math.max(24f, Math.round(h * 0.85f));
        @Nullable Widget slotWidget = bar.contentSlot();
        if (slotWidget != null) {
            caption = null;
            boolean vertical = bar.isVerticalWriting();
            var inner = limits.deflate(vertical ? 4f : pad * 2f + menuW, vertical ? pad * 2f + menuW : 4f);
            var cm = cx.layout(slotWidget, inner);
            float primaryW = Math.max(h, (vertical ? cm.height() : cm.width()) + pad * 2f);
            var size = limits.constrain(vertical ? new Size(h, primaryW + menuW) : new Size(primaryW + menuW, h));
            split(bar, new Rect(0f, 0f, size.width(), size.height()));
            var pb = bar.primaryBounds();
            cx.place(slotWidget, pb.centerX() - cm.width() * 0.5f, pb.centerY() - cm.height() * 0.5f);
            return LayoutMetrics.of(size.width(), size.height());
        }
        caption = label(bar, o.label(), tokens.typography().labelLarge());
        float iconEdge = 18f;
        float contentW = span(advance(bar, caption, o.label()), o.leadingIcon(), null, iconEdge, ICON_GAP);
        float primaryW = Math.max(h, contentW + pad * 2f);
        var metrics = measureBox(bar, limits, primaryW + menuW, h);
        split(bar, new Rect(0f, 0f, metrics.width(), metrics.height()));
        return metrics;
    }

    @Override
    public void paint(SplitButtonWidget.Bar bar, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        split(bar, box);
        var tokens = tokens(bar);
        var colors = tokens.colors();
        var o = bar.owner();
        boolean disabled = bar.isEffectivelyDisabled();
        boolean vertical = bar.isVerticalWriting();
        boolean rtl = bar.isRtlHorizontal();
        boolean menuOpen = o.isMenuOpen();
        float h = SkinDrawing.thickness(bar, box);
        float outerR = h * 0.5f;
        float innerR = Math.min(outerR, 4f);

        Rect pb = bar.primaryBounds();
        Rect mb = bar.menuBounds();
        // Inset inner facing edges by half the gap so visual separation is exactly 2dp.
        Rect pDraw = vertical ? new Rect(pb.x(), pb.y(), pb.width(), Math.max(0f, pb.height() - GAP * 0.5f))
                : rtl ? new Rect(pb.x() + GAP * 0.5f, pb.y(), Math.max(0f, pb.width() - GAP * 0.5f), pb.height())
                : new Rect(pb.x(), pb.y(), Math.max(0f, pb.width() - GAP * 0.5f), pb.height());
        Rect mDraw = vertical ? new Rect(mb.x(), mb.y() + GAP * 0.5f, mb.width(), Math.max(0f, mb.height() - GAP * 0.5f))
                : rtl ? new Rect(mb.x(), mb.y(), Math.max(0f, mb.width() - GAP * 0.5f), mb.height())
                : new Rect(mb.x() + GAP * 0.5f, mb.y(), Math.max(0f, mb.width() - GAP * 0.5f), mb.height());

        CornerRadii pRadii = vertical
                ? new CornerRadii(outerR, outerR, innerR, innerR)
                : rtl ? new CornerRadii(innerR, outerR, outerR, innerR)
                : new CornerRadii(outerR, innerR, innerR, outerR);
        float menuInner = menuOpen ? outerR : innerR;
        CornerRadii mRadii = vertical
                ? new CornerRadii(menuInner, menuInner, outerR, outerR)
                : rtl ? new CornerRadii(outerR, menuInner, menuInner, outerR)
                : new CornerRadii(menuInner, outerR, outerR, menuInner);

        var pShape = RoundedRect.of(pDraw, pRadii);
        var mShape = RoundedRect.of(mDraw, mRadii);

        Color container = Color.TRANSPARENT;
        boolean outline = o.controlStyle() == ControlStyle.OUTLINE && !o.isChecked();
        if (disabled) {
            if (o.controlStyle() == ControlStyle.FILL || o.isChecked()) {
                container = withAlpha(colors.onSurface(), M3StateLayer.EXPRESSIVE_DISABLED_CONTAINER_ALPHA);
            }
        } else if (o.isChecked() || (o.variant() == ControlVariant.ACCENT && o.controlStyle() == ControlStyle.FILL)) {
            container = colors.primary();
        } else if (o.variant() == ControlVariant.NEGATIVE && o.controlStyle() == ControlStyle.FILL) {
            container = colors.error();
        } else if (o.controlStyle() == ControlStyle.FILL) {
            container = o.variant() == ControlVariant.PRIMARY
                    ? colors.secondaryContainer() : colors.surfaceContainerLow();
        }

        if (container.alpha() > 0f) {
            canvas.fillRoundedRect(pShape, Brush.solid(container));
            canvas.fillRoundedRect(mShape, Brush.solid(container));
        }
        if (outline) {
            Color edge = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                    : o.variant() == ControlVariant.NEGATIVE ? colors.error() : colors.outline();
            border(canvas, pDraw, pRadii, 1f, edge);
            border(canvas, mDraw, mRadii, 1f, edge);
        }

        Color ink = primaryInk(bar);
        if (!disabled) {
            boolean pHover = bar.hasPartPseudoState(SplitButtonWidget.PRIMARY_PART, PseudoState.HOVERED);
            boolean pFocus = bar.hasPartPseudoState(SplitButtonWidget.PRIMARY_PART, PseudoState.FOCUS_VISIBLE);
            boolean pPress = bar.hasPartPseudoState(SplitButtonWidget.PRIMARY_PART, PseudoState.PRESSED);
            feedback.paint(bar, canvas, pDraw, pShape, ink, pHover, pFocus, pPress, SplitButtonWidget.PRIMARY_PART);

            boolean mHover = bar.hasPartPseudoState(SplitButtonWidget.MENU_PART, PseudoState.HOVERED);
            boolean mFocus = bar.hasPartPseudoState(SplitButtonWidget.MENU_PART, PseudoState.FOCUS_VISIBLE);
            boolean mPress = bar.hasPartPseudoState(SplitButtonWidget.MENU_PART, PseudoState.PRESSED) || menuOpen;
            feedback.paint(bar, canvas, mDraw, mShape, ink, mHover, mFocus, mPress, SplitButtonWidget.MENU_PART);
        }

        if (bar.contentSlot() == null) {
            content(bar, canvas, pDraw, caption, o.leadingIcon(), null, 18f, ICON_GAP, ICON_STROKE, ink);
        }
        float chevronEdge = 16f;
        var chevronBox = new Rect(mDraw.centerX() - chevronEdge * 0.5f, mDraw.centerY() - chevronEdge * 0.5f,
                chevronEdge, chevronEdge);
        VectorIcons.paint(canvas, menuOpen ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN,
                chevronBox, ink, ICON_STROKE);
        outerFocusRing(bar, canvas, box, pDraw, pRadii, SplitButtonWidget.PRIMARY_PART, tokens);
        outerFocusRing(bar, canvas, box, mDraw, mRadii, SplitButtonWidget.MENU_PART, tokens);
    }

    private static void split(SplitButtonWidget.Bar bar, Rect box) {
        float h = SkinDrawing.thickness(bar, box);
        float len = SkinDrawing.length(bar, box);
        float menuExtent = Math.min(len * 0.5f, Math.max(24f, Math.round(h * 0.85f)));
        float primaryExtent = Math.max(0f, len - menuExtent);
        bar.setPartBounds(
                slot(bar, box, 0f, primaryExtent, h),
                slot(bar, box, primaryExtent, menuExtent, h));
    }
}
