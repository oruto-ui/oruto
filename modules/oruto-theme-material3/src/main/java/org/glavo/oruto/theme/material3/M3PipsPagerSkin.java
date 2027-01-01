package org.glavo.oruto.theme.material3;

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

/// Material Design 3 pips pager skin featuring an elongated active pill dot.
@NotNullByDefault
final class M3PipsPagerSkin implements ControlSkin<PipsPagerWidget> {
    @Override
    public LayoutMetrics measure(PipsPagerWidget c, LayoutContext cx, BoxConstraints limits) {
        int visible = Math.max(1, c.visibleCount());
        float navPad = c.showsNavigationButtons() ? PipsPagerWidget.NAV_BUTTON_SIZE + 4f : 0f;
        float span = visible * PipsPagerWidget.PIP_PITCH + 12f + navPad * 2f + 8f;
        var size = c.orientation() == ScrollAxis.HORIZONTAL
                ? new Size(span, 24f) : new Size(24f, span);
        size = limits.constrain(size);
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(PipsPagerWidget c, Canvas canvas, Rect box, float scale) {
        var theme = Theme.from(c.environment());
        var scheme = Material3Tokens.from(c.environment()).colors();
        var p = theme.palette();
        boolean disabled = c.isEffectivelyDisabled();
        PipsPagerWidget.paintPips(c, canvas, box,
                disabled ? p.textDisabled() : scheme.primary(),
                disabled ? p.borderSubtle() : scheme.outlineVariant(),
                scheme.onSurface(), p.textDisabled(), 6f, 18f, scheme.primary());
    }
}
