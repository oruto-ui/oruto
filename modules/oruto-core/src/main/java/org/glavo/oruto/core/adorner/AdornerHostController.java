package org.glavo.oruto.core.adorner;

import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Host contract exposed via {@code Environment.ADORNER_HOST} for attaching hit-testable interactive adorners.
@NotNullByDefault
public interface AdornerHostController {
    /// Attaches an interactive widget adorner anchored to {@code target} (and optional {@code part}).
    AdornerHandle attachWidget(Widget target, @Nullable PartId part, AdornerVisibility visibility,
                               Function<ReadableSignal<AdornerGeometry>, WidgetSource> builder);

    /// Convenience overload attaching an interactive adorner to the entire {@code target} with
    /// {@link AdornerVisibility#WHEN_TARGET_VISIBLE}.
    default AdornerHandle attachWidget(Widget target,
                                       Function<ReadableSignal<AdornerGeometry>, WidgetSource> builder) {
        return attachWidget(target, null, AdornerVisibility.WHEN_TARGET_VISIBLE, builder);
    }
}
