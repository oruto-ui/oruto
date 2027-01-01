package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Tab strip using the shared workspace scrolling and drag geometry.
@NotNullByDefault
final class S2TabsBarSkin<K> extends TabsWidget.Skin<K> {
    /// Paints visible tab fragments without recentering partially scrolled labels.
    @Override public void paint(TabsWidget.Bar<K> c, Canvas canvas, Rect box, float scale) {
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
            var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : p.textSecondary();
            int index = i;
            canvas.withClip(visible, clip -> {
                if (!disabled && (c.isHovered(index) || c.draggedIndex() == index || c.hasPartPseudoState(part, PseudoState.PRESSED))) {
                    var fill = c.draggedIndex() == index ? p.selectionFill()
                            : c.hasPartPseudoState(part, PseudoState.PRESSED) ? p.surfaceActive() : p.surfaceHover();
                    clip.fillRoundedRect(rounded(tab.inset(2, 3), thickness(c, tab) / 2), Brush.solid(fill));
                }
                float span = Math.max(0, length(c, tab) - (c.isClosable(index) ? 22 : 0));
                var body = slot(c, tab, 0, span, thickness(c, tab));
                content(c, clip, body, measuredLabel(index), item.icon(), null, 14, ICON_GAP, ICON_STROKE, ink);
                if (c.isClosable(index)) {
                    var close = button(c, tab);
                    if (!disabled && c.hasPartPseudoState(c.closePart(index), PseudoState.HOVERED)) {
                        clip.fillRoundedRect(rounded(close, 10), Brush.solid(p.surfaceActive()));
                    }
                    VectorIcons.paint(clip, StandardIcon.CLOSE, close.inset(3, 3), ink, 1.6f);
                }
                if (selected) {
                    var bar = indicator(c, tab);
                    clip.fillRoundedRect(rounded(bar, 1.25f), Brush.solid(disabled ? p.textDisabled() : p.accent()));
                }
            });
            focus(c, canvas, visible, tab, 8, part);
        }
        if (c.draggedIndex() >= 0) paintDragIndicator(c, canvas, box);
    }

    /// Places the active marker at block-end in every writing mode.
    private Rect indicator(TabsWidget.Bar<K> c, Rect b) {
        var inner = b.inset(6, 6);
        if (!c.isVerticalWriting()) return new Rect(inner.x(), b.maxY() - 2.5f, inner.width(), 2.5f);
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        return new Rect(reverse ? b.x() : b.maxX() - 2.5f, inner.y(), 2.5f, inner.height());
    }
}
