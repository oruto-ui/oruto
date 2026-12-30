package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ExclusionFlowWidget}.
@NotNullByDefault
public final class ExclusionFlow extends AbstractWidgetSpec<ExclusionFlow> {
    /// Flowing text body specification.
    private final WidgetSpec body;
    /// Floating obstacles anchored along start/end edges.
    private final @Unmodifiable List<FloatingItem> floats;

    /// Full immutable constructor.
    private ExclusionFlow(WidgetModifiers modifiers, WidgetSpec body, @Unmodifiable List<FloatingItem> floats) {
        super(modifiers);
        this.body = Objects.requireNonNull(body, "body");
        this.floats = floats;
    }

    /// Creates an exclusion flow spec wrapping {@code body} around {@code floats}.
    public static ExclusionFlow of(WidgetSpec body, FloatingItem... floats) {
        return new ExclusionFlow(WidgetModifiers.EMPTY, body, List.of(floats));
    }

    /// Creates an exclusion flow spec wrapping {@code body} around {@code floats}.
    public static ExclusionFlow of(WidgetSpec body, List<FloatingItem> floats) {
        return new ExclusionFlow(WidgetModifiers.EMPTY, body, List.copyOf(floats));
    }

    @Override
    protected ExclusionFlow withModifiers(WidgetModifiers next) {
        return new ExclusionFlow(next, body, floats);
    }

    /// Returns a copy replacing the floating items list.
    public ExclusionFlow floats(FloatingItem... items) {
        return floats(List.of(items));
    }

    /// Returns a copy replacing the floating items list from a snapshot.
    public ExclusionFlow floats(List<FloatingItem> items) {
        return new ExclusionFlow(modifiers, body, List.copyOf(items));
    }

    @Override
    protected Widget createWidget() {
        return ExclusionFlowWidget.of(body, floats);
    }
}
