package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.TabStyle;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 tab strip with surface background, bottom divider, and rounded-top active indicator pill.
@NotNullByDefault
final class M3TabsBarSkin<K> extends TabsWidget.Skin<K> {
    /// Contact and transition state for this presentation.
    private final M3Feedback feedback = new M3Feedback();
    /// Cached `titleSmall` shaped labels aligned with `c.items()`.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Observes pointer input independently of selection.
    @Override public void onPointer(TabsWidget.Bar<K> c, RoutedEventContext<PointerEvent> cx) {
        feedback.pointer(c, cx);
    }

    /// Releases unfinished transitions on replacement.
    @Override public void uninstall(TabsWidget.Bar<K> c) { feedback.detach(); }

    /// Returns MD3 contrasting foreground ink for custom tab header content.
    @Override
    protected Color headerInk(TabsWidget.Bar<K> c, int index) {
        var colors = tokens(c).colors();
        var item = c.items().get(index);
        boolean disabled = item.disabled() || c.isEffectivelyDisabled();
        boolean selected = c.selectedKey().equals(item.key());
        Color activeInk = c.tabStyle() == TabStyle.SECONDARY ? colors.onSurface() : colors.primary();
        return disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : selected ? activeInk : colors.onSurfaceVariant();
    }

    /// Reserves `24dp` for MD3 tab close buttons.
    @Override
    protected float closeSlotExtent() {
        return 24f;
    }

    /// Measures PRIMARY tabs at `64dp` with icons (`48dp` text-only) and SECONDARY tabs at `48dp` always.
    @Override
    public LayoutMetrics measure(TabsWidget.Bar<K> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        var role = tokens(c).typography().titleSmall();
        boolean hasIcon = false;
        for (var item : c.items()) {
            if (item.icon() != null) hasIcon = true;
            captions.add(label(c, item.label(), role));
        }
        float targetH = c.tabStyle() == TabStyle.SECONDARY ? 48f : (hasIcon ? 64f : 48f);
        var mode = cx.writingMode();
        float block = Math.clamp(targetH, limits.minBlock(mode), limits.maxBlock(mode));
        return super.measure(c, cx, BoxConstraints.fromLogical(mode,
                limits.minInline(mode), limits.maxInline(mode), block, block));
    }

    /// Paints tabs with MD3 state-layer hover/press feedback and active primary indicator bar.
    @Override
    public void paint(TabsWidget.Bar<K> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        canvas.fillRect(box, Brush.solid(colors.surface()));
        if (!c.isVerticalWriting()) {
            canvas.fillRect(new Rect(box.x(), box.maxY() - 1f, box.width(), 1f),
                    Brush.solid(colors.outlineVariant()));
        } else {
            boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
            canvas.fillRect(new Rect(reverse ? box.x() : box.maxX() - 1f, box.y(), 1f, box.height()),
                    Brush.solid(colors.outlineVariant()));
        }

        var view = track(c, box);
        boolean secondary = c.tabStyle() == TabStyle.SECONDARY;
        for (int i = 0; i < c.items().size(); i++) {
            var item = c.items().get(i);
            var tab = segment(c, box, i);
            var visible = tab.intersect(view);
            if (visible.isEmpty()) continue;
            var part = c.part(i);
            boolean disabled = item.disabled() || c.isEffectivelyDisabled();
            boolean selected = c.selectedKey().equals(item.key());
            boolean hovered = !disabled && c.isHovered(i);
            boolean focused = !disabled && c.hasPartPseudoState(part, PseudoState.FOCUS_VISIBLE);
            boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);
            boolean engaged = hovered || focused || pressed;
            var activeInk = secondary ? colors.onSurface() : colors.primary();
            var ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                    : selected ? activeInk
                    : engaged ? colors.onSurface() : colors.onSurfaceVariant();
            @Nullable var shaped = i < captions.size() ? captions.get(i) : measuredLabel(i);
            int index = i;
            canvas.withClip(visible, clip -> {
                if (c.draggedIndex() == index) {
                    clip.fillRect(tab, Brush.solid(M3StateLayer.overlayColor(colors.primary(), M3StateLayer.DRAG_ALPHA)));
                } else if (!disabled) {
                    feedback.paint(c, clip, box, RoundedRect.of(tab, CornerRadii.ZERO),
                            selected ? activeInk : colors.onSurface(), colors.primary(),
                            hovered, focused, pressed, false, part);
                }
                if (c.headerWidget(index) == null) {
                    float span = Math.max(0f, length(c, tab) - (c.isClosable(index) ? 24f : 0f));
                    var body = slot(c, tab, 0f, span, thickness(c, tab));
                    if (secondary) {
                        content(c, clip, body, shaped, item.icon(), null, 20f, 8f, ICON_STROKE, ink);
                    } else if (!c.isVerticalWriting() && item.icon() != null && body.height() >= 60f) {
                        var iconRect = new Rect(body.centerX() - 12f, body.y() + 10f, 24f, 24f);
                        VectorIcons.paint(clip, item.icon(), iconRect, ink, 1.8f);
                        var textRect = new Rect(body.x(), body.y() + 38f, body.width(), Math.max(0f, body.height() - 42f));
                        centered(clip, textRect, shaped, ink);
                    } else {
                        content(c, clip, body, shaped, item.icon(), null, 24f, ICON_GAP, ICON_STROKE, ink);
                    }
                }
                if (c.isClosable(index)) {
                    var close = button(c, tab);
                    if (!disabled && c.hasPartPseudoState(c.closePart(index), PseudoState.HOVERED)) {
                        clip.fillCircle(close.centerX(), close.centerY(), Math.min(close.width(), close.height()) / 2f,
                                Brush.solid(M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.HOVER_ALPHA)));
                    }
                    drawClose(clip, close.inset(3f, 3f), ink, 1.6f);
                }
            });
            if (selected) {
                if (secondary) {
                    var bar = secondaryIndicator(c, tab);
                    canvas.withClip(view, layer -> layer.fillRoundedRect(RoundedRect.of(bar, CornerRadii.ZERO),
                            Brush.solid(disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                                    : colors.primary())));
                } else {
                    float contentSpan = advance(c, shaped, item.label());
                    var bar = indicator(c, tab, contentSpan);
                    var radii = c.isVerticalWriting()
                            ? (c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                                ? new CornerRadii(0f, 3f, 3f, 0f) : new CornerRadii(3f, 0f, 0f, 3f))
                            : new CornerRadii(3f, 3f, 0f, 0f);
                    canvas.withClip(view, layer -> layer.fillRoundedRect(RoundedRect.of(bar, radii),
                            Brush.solid(disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                                    : colors.primary())));
                }
            }
            innerFocusRing(c, canvas, visible, 0f, part, tokens);
        }
        if (c.draggedIndex() >= 0) {
            paintDragIndicator(c, canvas, box);
        }
    }

    /// Places the flat `2dp` full-segment-width MD3 secondary active indicator along the tab's block-end edge.
    private Rect secondaryIndicator(TabsWidget.Bar<K> c, Rect tab) {
        var spec = tokens(c).motion().defaultSpatial();
        float center = feedback.spring("center").animateTo(c, c.isVerticalWriting() ? tab.centerY() : tab.centerX(), spec);
        float tabSpan = c.isVerticalWriting() ? tab.height() : tab.width();
        float extent = Math.max(0f, feedback.spring("extent").animateTo(c, tabSpan, spec));
        if (!c.isVerticalWriting()) {
            return new Rect(center - extent / 2f, tab.maxY() - 2f, extent, 2f);
        }
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        return new Rect(reverse ? tab.x() : tab.maxX() - 2f, center - extent / 2f, 2f, extent);
    }

    /// Places the `3dp`-tall MD3 active indicator pill centered along the tab's block-end edge.
    private Rect indicator(TabsWidget.Bar<K> c, Rect tab, float contentSpan) {
        var spec = tokens(c).motion().defaultSpatial();
        float center = feedback.spring("center").animateTo(c, c.isVerticalWriting() ? tab.centerY() : tab.centerX(), spec);
        float tabSpan = c.isVerticalWriting() ? tab.height() : tab.width();
        float target = Math.max(24f, Math.min(tabSpan, contentSpan - 4f));
        float extent = Math.max(0f, feedback.spring("extent").animateTo(c, target, spec));
        if (!c.isVerticalWriting()) {
            return new Rect(center - extent / 2f, tab.maxY() - 3f, extent, 3f);
        }
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        return new Rect(reverse ? tab.x() : tab.maxX() - 3f, center - extent / 2f, 3f, extent);
    }
}
