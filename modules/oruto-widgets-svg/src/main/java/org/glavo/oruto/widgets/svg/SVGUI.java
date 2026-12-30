package org.glavo.oruto.widgets.svg;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.ComponentSpec;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.svg.SVGDocument;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Isolated declarative static entry point for {@code oruto-widgets-svg}.
@NotNullByDefault
public final class SVGUI {
    /// Non-instantiable namespace.
    private SVGUI() {}

    /// Creates a reusable {@link WidgetSpec} displaying a static {@link SVGDocument}.
    public static WidgetSpec svg(SVGDocument document) {
        Objects.requireNonNull(document, "document");
        return ComponentSpec.of(() -> SVGWidget.of(document));
    }

    /// Creates a reusable {@link WidgetSpec} displaying a reactive {@link SVGDocument}.
    public static WidgetSpec svg(ReadableSignal<@Nullable SVGDocument> document) {
        Objects.requireNonNull(document, "document");
        return ComponentSpec.of(() -> SVGWidget.controlled(document));
    }
}
