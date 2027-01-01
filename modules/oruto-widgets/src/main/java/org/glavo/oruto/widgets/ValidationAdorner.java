package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.adorner.AdornerVisibility;
import org.glavo.oruto.core.adorner.PaintAdorner;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Non-layout-shifting validation error adorner painting a negative outline and corner alert badge
/// in the top-level unclipped overlay whenever an error message is non-blank.
@NotNullByDefault
public final class ValidationAdorner {
    /// Utility class only.
    private ValidationAdorner() {}

    /// Builds a directive attaching a reactive zero-node validation error adorner while the widget is active.
    public static WidgetDirective directive(ReadableSignal<@Nullable String> errorMessage) {
        Objects.requireNonNull(errorMessage, "errorMessage");
        return widget -> widget.whenActive(activeScope -> {
            var handle = widget.runtime().adorners().attachPaint(
                    widget, null, 10, AdornerVisibility.WHEN_TARGET_VISIBLE,
                    activeScope, painter(widget, errorMessage));
            activeScope.watch(errorMessage, (_, _) -> handle.invalidate(), WatchOptions.DEFAULT);
            activeScope.onDispose(handle::close);
        });
    }

    /// Creates a {@link PaintAdorner} rendering a negative frame and exclamation badge when
    /// {@code errorMessage} is non-blank.
    public static PaintAdorner painter(Widget target, ReadableSignal<@Nullable String> errorMessage) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(errorMessage, "errorMessage");
        return (canvas, geometry) -> {
            @Nullable String message = errorMessage.peek();
            if (message == null || message.isBlank()) return;
            Color negative = Theme.from(target.environment()).palette().negative();
            var strokeBrush = Brush.solid(negative);
            var whiteBrush = Brush.solid(Color.WHITE);
            canvas.withTransform(geometry.localToWorld(), c -> {
                Rect lb = geometry.localBounds();
                c.strokeRoundedRect(RoundedRect.of(lb.outset(1.5f, 1.5f), CornerRadii.all(6f)), 2f, strokeBrush);
                float cx = lb.maxX() + 1f;
                float cy = lb.y() - 1f;
                c.fillCircle(cx, cy, 6f, strokeBrush);
                c.fillRect(new Rect(cx - 0.9f, cy - 3.6f, 1.8f, 4.4f), whiteBrush);
                c.fillCircle(cx, cy + 2.6f, 0.95f, whiteBrush);
            });
        };
    }
}
