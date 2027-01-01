package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;

/// Elevated surface shared by Material 3 date and time pickers.
@NotNullByDefault
final class M3PickerSurface extends ContainerWidget implements UnderlayPainter {
    /// Maximum width of the picker in logical pixels.
    static final float MAX_WIDTH = 360f;
    /// The docked date picker uses a smaller corner radius.
    private final boolean docked;
    /// The time picker centers its content inside a padded surface.
    private final boolean time;

    /// Creates an opaque picker surface.
    private M3PickerSurface(Widget content, boolean docked, boolean time) {
        this.docked = docked;
        this.time = time;
        children(content);
        hitTestPolicy(HitTestPolicy.OPAQUE);
    }

    /// Wraps a fixed-width calendar or date input.
    static M3PickerSurface date(Widget content, boolean docked) {
        return new M3PickerSurface(content, docked, false);
    }

    /// Wraps a content-sized clock or time input.
    static M3PickerSurface time(Widget content) {
        return new M3PickerSurface(content, false, true);
    }

    /// Paints the high container color at elevation level three.
    @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        float r = docked ? tokens.shapes().large() : tokens.shapes().extraLarge();
        var shape = RoundedRect.of(bounds, CornerRadii.all(r));
        Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_3, 1f);
        canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainerHigh()));
    }

    /// Constrains the content to the available width including picker-specific padding.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float pad = time ? 24f : 0f;
        float maxWidth = Math.min(MAX_WIDTH, limits.maxWidth());
        var inner = new BoxConstraints(0f, maxWidth, 0f, limits.maxHeight()).deflate(2f * pad, 2f * pad);
        var child = children().getFirst();
        var content = cx.layout(child, inner, false);
        float width = time ? Math.max(304f, content.width() + 2f * pad) : maxWidth;
        var size = limits.constrain(new Size(width, content.height() + 2f * pad));
        cx.place(child, time ? (size.width() - content.width()) * 0.5f : 0f, pad);
        return LayoutMetrics.of(size.width(), size.height());
    }
}
