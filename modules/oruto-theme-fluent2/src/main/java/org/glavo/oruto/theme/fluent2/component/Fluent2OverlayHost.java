package org.glavo.oruto.theme.fluent2.component;

import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.jetbrains.annotations.NotNullByDefault;

/// Two-layer host placing an overlay panel cleanly above a base shell layout.
@NotNullByDefault
final class Fluent2OverlayHost extends ContainerWidget {
    private final Widget base;
    private final Widget overlay;

    Fluent2OverlayHost(Widget base, Widget overlay) {
        this.base = base;
        this.overlay = overlay;
        children(base, overlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var baseMetrics = cx.layout(base, limits, false);
        cx.place(base, 0f, 0f);
        cx.layout(overlay, BoxConstraints.tightFor(baseMetrics.width(), baseMetrics.height()), false);
        cx.place(overlay, 0f, 0f);
        return baseMetrics;
    }
}
