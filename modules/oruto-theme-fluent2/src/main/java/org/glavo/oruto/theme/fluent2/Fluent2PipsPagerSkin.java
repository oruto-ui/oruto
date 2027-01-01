package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.PipsPagerWidget;
import org.jetbrains.annotations.NotNullByDefault;

/// WinUI 3 Fluent 2 pips pager skin with subtle neutral inactive dots and an expanding active pip.
@NotNullByDefault
final class Fluent2PipsPagerSkin implements ControlSkin<PipsPagerWidget> {
    @Override
    public LayoutMetrics measure(PipsPagerWidget c, LayoutContext cx, BoxConstraints limits) {
        int visible = Math.max(1, c.visibleCount());
        float navPad = c.showsNavigationButtons() ? PipsPagerWidget.NAV_BUTTON_SIZE + 4f : 0f;
        float span = visible * PipsPagerWidget.PIP_PITCH + navPad * 2f + 10f;
        var size = c.orientation() == ScrollAxis.HORIZONTAL
                ? new Size(span, 24f) : new Size(24f, span);
        size = limits.constrain(size);
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(PipsPagerWidget c, Canvas canvas, Rect box, float scale) {
        var p = Theme.from(c.environment()).palette();
        boolean disabled = c.isEffectivelyDisabled();
        PipsPagerWidget.paintPips(c, canvas, box,
                disabled ? p.textDisabled() : p.accent(),
                disabled ? p.borderSubtle() : p.borderStrong(),
                p.textPrimary(), p.textDisabled(), 5.5f, 8.5f, p.focusRing());
    }
}
