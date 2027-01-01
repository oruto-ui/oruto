package org.glavo.oruto.core.interaction;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Mount-scoped visual feedback presenter created by an {@link Indication}.
@NotNullByDefault
public interface IndicationInstance {
    /// Singleton no-op instance performing no drawing and holding no resources.
    IndicationInstance NOOP = (_, _, _, _, _) -> {};

    /// Paints feedback for the widget or {@code part} clipped to {@code shape} using {@code ink}.
    void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink, @Nullable PartId part);

    /// Paints feedback for the entire widget shape.
    default void paint(Canvas canvas, Rect bounds, RoundedRect shape, Color ink) {
        paint(canvas, bounds, shape, ink, null);
    }

    /// Releases subscriptions and animation registrations held by this instance.
    default void detach() {}
}
