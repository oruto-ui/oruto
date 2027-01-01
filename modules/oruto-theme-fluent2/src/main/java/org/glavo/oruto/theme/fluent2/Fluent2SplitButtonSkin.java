package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeContrast;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.SplitButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.span;

/// WinUI 3 / Fluent 2 seamless split button with `4dp` corners, `1dp` internal divider,
/// `Fluent2ElevationBorder`, and accent fill for checked toggle-split or accent variants.
@NotNullByDefault
final class Fluent2SplitButtonSkin implements SplitButtonWidget.BarSkin {
    /// Cached label layout from the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public Color primaryInk(SplitButtonWidget.Bar bar) {
        var p = bar.theme().palette();
        var o = bar.owner();
        if (bar.isEffectivelyDisabled()) return p.textDisabled();
        boolean accentFill = o.isChecked() || (o.variant() == ControlVariant.ACCENT && o.controlStyle() == ControlStyle.FILL);
        boolean negFill = o.variant() == ControlVariant.NEGATIVE && o.controlStyle() == ControlStyle.FILL && !o.isChecked();
        if (accentFill) return p.onAccent();
        if (negFill) return p.onNegative();
        if (o.variant() == ControlVariant.NEGATIVE) return p.negative();
        return p.textPrimary();
    }

    @Override
    public float primaryCornerRadius(SplitButtonWidget.Bar bar, Rect box) {
        return bar.theme().metrics().radiusSm();
    }

    @Override
    public LayoutMetrics measure(SplitButtonWidget.Bar bar, LayoutContext cx, BoxConstraints limits) {
        var theme = bar.theme();
        var o = bar.owner();
        float h = theme.height(o.size());
        float pad = theme.padding(o.size());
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
        caption = label(bar, o.label(), o.size(), o.isChecked() || o.variant() == ControlVariant.ACCENT ? 600 : 500);
        float iconEdge = Math.max(14f, theme.fontSize(o.size()));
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
        var theme = bar.theme();
        var p = theme.palette();
        var o = bar.owner();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = bar.isEffectivelyDisabled();
        boolean accentFill = o.isChecked() || (o.variant() == ControlVariant.ACCENT && o.controlStyle() == ControlStyle.FILL);
        boolean negFill = o.variant() == ControlVariant.NEGATIVE && o.controlStyle() == ControlStyle.FILL && !o.isChecked();
        boolean filled = accentFill || negFill || o.controlStyle() == ControlStyle.FILL;
        float r = theme.metrics().radiusSm();
        var shape = rounded(box, r);
        var pb = bar.primaryBounds();
        var mb = bar.menuBounds();

        Color base = disabled ? p.surfaceSubtle()
                : accentFill ? p.accent()
                : negFill ? p.negative()
                : filled ? p.surface()
                : Color.TRANSPARENT;
        if (base.alpha() > 0f) {
            canvas.fillRoundedRect(shape, Brush.solid(base));
        }

        canvas.withClip(shape, clip -> {
            paintPartState(bar, clip, pb, SplitButtonWidget.PRIMARY_PART, accentFill, negFill, filled);
            paintPartState(bar, clip, mb, SplitButtonWidget.MENU_PART, accentFill, negFill, filled);
        });

        Color ink = primaryInk(bar);
        Color divider = disabled ? p.borderSubtle()
                : (accentFill || negFill) ? ThemeContrast.withAlpha(ink, 0.28f)
                : p.borderSubtle();
        if (bar.isVerticalWriting()) {
            canvas.fillRect(new Rect(box.x(), pb.maxY() - 0.5f, box.width(), 1f), Brush.solid(divider));
        } else {
            float divX = bar.isRtlHorizontal() ? pb.x() - 0.5f : pb.maxX() - 0.5f;
            canvas.fillRect(new Rect(divX, box.y(), 1f, box.height()), Brush.solid(divider));
        }

        boolean anyPressed = !disabled
                && (bar.hasPartPseudoState(SplitButtonWidget.PRIMARY_PART, PseudoState.PRESSED)
                || bar.hasPartPseudoState(SplitButtonWidget.MENU_PART, PseudoState.PRESSED));
        if (!disabled && (filled || o.controlStyle() == ControlStyle.OUTLINE)) {
            paintElevationBorder(canvas, shape, dark, anyPressed, accentFill || negFill, hc);
        } else if (disabled) {
            border(canvas, box, r, 1f, p.borderSubtle());
        }

        if (bar.contentSlot() == null) {
            float iconEdge = Math.max(14f, theme.fontSize(o.size()));
            content(bar, canvas, pb, caption, o.leadingIcon(), null, iconEdge, ICON_GAP, ICON_STROKE, ink);
        }
        float chevronEdge = Math.max(12f, theme.fontSize(o.size()));
        var chevronBox = new Rect(mb.centerX() - chevronEdge * 0.5f, mb.centerY() - chevronEdge * 0.5f,
                chevronEdge, chevronEdge);
        paintIcon(canvas, o.isMenuOpen() ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN, chevronBox, ink);
        focus(bar, canvas, pb, r, SplitButtonWidget.PRIMARY_PART);
        focus(bar, canvas, mb, r, SplitButtonWidget.MENU_PART);
    }

    private static void paintPartState(SplitButtonWidget.Bar bar, Canvas canvas, Rect rect, PartId part,
                                       boolean accentFill, boolean negFill, boolean filled) {
        if (bar.isEffectivelyDisabled() || rect.isEmpty()) return;
        boolean pressed = bar.hasPartPseudoState(part, PseudoState.PRESSED)
                || (part == SplitButtonWidget.MENU_PART && bar.owner().isMenuOpen());
        boolean hovered = bar.hasPartPseudoState(part, PseudoState.HOVERED);
        if (!pressed && !hovered) return;
        var p = bar.theme().palette();
        Color overlay = accentFill ? (pressed ? p.accentActive() : p.accentHover())
                : negFill ? p.negativeHover()
                : pressed ? p.surfaceActive()
                : p.surfaceHover();
        canvas.fillRect(rect, Brush.solid(overlay));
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
