package org.glavo.oruto.widgets;

import java.util.HashSet;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Package-private custom row measurement and placement helper extracted from {@link PopupChoice.Skin}.
@NotNullByDefault
final class PopupChoiceCustomLayout {
    /// Utility holder only.
    private PopupChoiceCustomLayout() {}

    /// Measures each custom row wrapper once and places visible rows inside their open popup panels.
    static <C extends PopupChoice<C>> void layoutCustomRows(
            PopupChoice.Skin<C> skin,
            C c,
            LayoutContext cx,
            Rect triggerRect
    ) {
        if (!c.hasCustomContent() || c.children().isEmpty()) return;
        var mode = c.environment().get(Environment.WRITING_MODE);
        boolean vertical = mode.isVertical();
        boolean rtl = !vertical && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float maxPanelW = skin.maxPanelWidth(c);
        int count = c.labels.size();
        var measured = new @Nullable LayoutMetrics[count];
        for (int i = 0; i < count; i++) {
            @Nullable Widget w = c.customContentWidget(i);
            if (w == null) continue;
            int parent = c.parentIndex(i);
            float lead = skin.leadingGutter(c, parent);
            float trailing = rowTrailing(skin, c, parent, i, vertical);
            float maxInline = Float.isFinite(maxPanelW)
                    ? Math.max(0f, maxPanelW - lead - trailing) : Float.POSITIVE_INFINITY;
            var hm = cx.layout(w, BoxConstraints.fromLogical(mode, 0f, maxInline, 0f, Float.POSITIVE_INFINITY));
            measured[i] = hm;
            c.recordCustomRowSize(i, hm.width(), hm.height());
        }
        var visible = new HashSet<Integer>();
        if (c.isExpanded() && c.layoutGeometry() != null) {
            var panel = c.popup(triggerRect);
            for (var level : c.panels(triggerRect, panel)) {
                var rows = level.rows();
                int parent = rows.isEmpty() ? -1 : c.parentIndex(rows.getFirst().index());
                float lead = skin.leadingGutter(c, parent);
                for (var slot : rows) {
                    int i = slot.index();
                    @Nullable Widget w = c.customContentWidget(i);
                    @Nullable LayoutMetrics hm = measured[i];
                    if (w == null || hm == null) continue;
                    var r = slot.rect();
                    float trailing = rowTrailing(skin, c, parent, i, vertical);
                    var area = vertical
                            ? new Rect(r.x(), r.y() + lead, r.width(), Math.max(0f, r.height() - lead - trailing))
                            : new Rect(r.x() + (rtl ? trailing : lead), r.y(),
                                    Math.max(0f, r.width() - lead - trailing), r.height());
                    float px = vertical ? area.centerX() - hm.width() * 0.5f
                            : rtl ? area.maxX() - hm.width() : area.x();
                    float py = vertical ? area.y() : area.centerY() - hm.height() * 0.5f;
                    cx.place(w, px, py);
                    visible.add(i);
                }
            }
        }
        for (int i = 0; i < count; i++) {
            if (visible.contains(i)) continue;
            @Nullable Widget w = c.customContentWidget(i);
            if (w == null) continue;
            cx.place(w, 0f, 0f);
        }
        c.updateVisibleCustomRows(visible);
    }

    /// Computes trailing gutter space reserved for submenu chevrons and formatted shortcut labels.
    private static <C extends PopupChoice<C>> float rowTrailing(
            PopupChoice.Skin<C> skin, C c, int parent, int i, boolean vertical
    ) {
        float trailing = skin.trailingGutter(c, c.hasBranchItem(parent), i);
        String shortcut = c.hint(i);
        if (!shortcut.isEmpty()) {
            var hint = c.hintLabel(shortcut);
            trailing += PopupChoiceLayout.inlineSize(shortcut, hint, vertical) + skin.shortcutGap();
        }
        return trailing;
    }
}
