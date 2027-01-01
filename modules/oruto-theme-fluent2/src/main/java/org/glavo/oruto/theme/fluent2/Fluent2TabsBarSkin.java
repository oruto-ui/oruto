package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Fluent 2 tab strip featuring subtle hover fills and a crisp `3dp` centered rounded Accent active pill.
@NotNullByDefault
final class Fluent2TabsBarSkin<K> extends TabsWidget.Skin<K> {
    @Override
    public void paint(TabsWidget.Bar<K> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        var view = track(c, box);
        for (int i = 0; i < c.items().size(); i++) {
            var item = c.items().get(i);
            var tab = segment(c, box, i);
            var visible = tab.intersect(view);
            if (visible.isEmpty()) continue;
            var part = c.part(i);
            boolean disabled = item.disabled() || c.isEffectivelyDisabled();
            boolean selected = c.selectedKey().equals(item.key());
            boolean hovered = !disabled && (c.isHovered(i) || c.hasPartPseudoState(part, PseudoState.HOVERED));
            boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);
            var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : p.textSecondary();
            int index = i;
            canvas.withClip(visible, clip -> {
                if (pressed || hovered || c.draggedIndex() == index) {
                    var fill = c.draggedIndex() == index ? p.selectionFill()
                            : pressed ? p.surfaceActive() : p.surfaceHover();
                    clip.fillRoundedRect(rounded(tab.inset(2f, 3f), 4f), Brush.solid(fill));
                }
                if (c.headerWidget(index) == null) {
                    float span = Math.max(0f, length(c, tab) - (c.isClosable(index) ? 22f : 0f));
                    var body = slot(c, tab, 0f, span, thickness(c, tab));
                    content(c, clip, body, measuredLabel(index), item.icon(), null, 14f, ICON_GAP, ICON_STROKE, ink);
                }
                if (c.isClosable(index)) {
                    var close = button(c, tab);
                    if (!disabled && c.hasPartPseudoState(c.closePart(index), PseudoState.HOVERED)) {
                        clip.fillRoundedRect(rounded(close, 4f), Brush.solid(p.surfaceActive()));
                    }
                    paintIcon(clip, StandardIcon.CLOSE, close.inset(3f, 3f), ink);
                }
                if (selected) {
                    var accent = disabled ? p.textDisabled() : p.accent();
                    if (!c.isVerticalWriting()) {
                        paintSelectionPillHorizontal(clip, tab, accent);
                    } else {
                        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
                        float h = Math.max(8f, Math.min(tab.height() - 12f, tab.height() * 0.65f));
                        float x = reverse ? tab.x() : tab.maxX() - 3f;
                        clip.fillRoundedRect(rounded(new Rect(x, tab.centerY() - h * 0.5f, 3f, h), 1.5f),
                                Brush.solid(accent));
                    }
                }
            });
            focus(c, canvas, visible.inset(1f, 1f), 4f, part);
        }
        if (c.draggedIndex() >= 0) paintDragIndicator(c, canvas, box);
    }
}
