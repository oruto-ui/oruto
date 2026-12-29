package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.Tabs;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 tab strip with surface background, bottom divider, and rounded-top active indicator pill.
@NotNullByDefault
final class M3TabsBarSkin<K> extends Tabs.Skin<K> {
    /// Contact and transition state for this presentation.
    private final M3Feedback feedback = new M3Feedback();

    /// Observes pointer input independently of selection.
    @Override public void onPointer(Tabs.Bar<K> c, RoutedEventContext<PointerEvent> cx) {
        feedback.pointer(c, cx);
    }

    /// Releases unfinished transitions on replacement.
    @Override public void uninstall(Tabs.Bar<K> c) { feedback.detach(); }

    /// Paints tabs with MD3 state-layer hover/press feedback and active primary indicator bar.
    @Override
    public void paint(Tabs.Bar<K> c, Canvas canvas, Rect box, float scale) {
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
            var ink = disabled ? withAlpha(colors.onSurface(), 0.38f)
                    : selected ? colors.primary() : colors.onSurfaceVariant();
            int index = i;
            canvas.withClip(visible, clip -> {
                if (c.draggedIndex() == index) {
                    clip.fillRect(tab, Brush.solid(M3StateLayer.overlayColor(colors.primary(), M3StateLayer.DRAG_ALPHA)));
                } else if (!disabled) {
                    feedback.paint(c, clip, box, RoundedRect.of(tab, CornerRadii.ZERO),
                            selected ? colors.primary() : colors.onSurface(), hovered, focused, pressed, part);
                }
                float span = Math.max(0f, length(c, tab) - (c.isClosable(index) ? 24f : 0f));
                var body = slot(c, tab, 0f, span, thickness(c, tab));
                content(c, clip, body, measuredLabel(index), item.icon(), null, 16f, ink);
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
                var bar = indicator(c, tab);
                var radii = c.isVerticalWriting()
                        ? (c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL
                            ? new CornerRadii(0f, 3f, 3f, 0f) : new CornerRadii(3f, 0f, 0f, 3f))
                        : new CornerRadii(3f, 3f, 0f, 0f);
                canvas.withClip(view, layer -> layer.fillRoundedRect(RoundedRect.of(bar, radii),
                        Brush.solid(disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.primary())));
            }
            focusRing(c, canvas, visible, tab, tokens.shapes().small(), part, tokens);
        }
        if (c.draggedIndex() >= 0) {
            paintDragIndicator(c, canvas, box);
        }
    }

    /// Places the `3dp`-tall MD3 active indicator pill centered along the tab's block-end edge.
    private Rect indicator(Tabs.Bar<K> c, Rect tab) {
        var spec = tokens(c).motion().defaultSpatial();
        float center = feedback.spring("center").animateTo(c, c.isVerticalWriting() ? tab.centerY() : tab.centerX(), spec);
        if (!c.isVerticalWriting()) {
            float inset = Math.min(12f, tab.width() * 0.16f);
            float w = Math.max(24f, tab.width() - 2f * inset);
            w = Math.max(0f, feedback.spring("extent").animateTo(c, w, spec));
            return new Rect(center - w / 2f, tab.maxY() - 3f, w, 3f);
        }
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float inset = Math.min(12f, tab.height() * 0.16f);
        float h = Math.max(24f, tab.height() - 2f * inset);
        h = Math.max(0f, feedback.spring("extent").animateTo(c, h, spec));
        return new Rect(reverse ? tab.x() : tab.maxX() - 3f, center - h / 2f, 3f, h);
    }
}
