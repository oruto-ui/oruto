package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.ExclusionFlow;
import org.glavo.oruto.core.widgets.FloatingItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link ExclusionFlow}.
@NotNullByDefault
public final class ExclusionFlowSpec extends AbstractWidgetSpec<ExclusionFlowSpec> {
    /// Flowing text body specification.
    private final WidgetSpec body;
    /// Floating obstacles anchored along start/end edges.
    private final @Unmodifiable List<FloatingItem> floats;

    /// Full immutable constructor.
    private ExclusionFlowSpec(WidgetModifiers modifiers, WidgetSpec body, @Unmodifiable List<FloatingItem> floats) {
        super(modifiers);
        this.body = Objects.requireNonNull(body, "body");
        this.floats = floats;
    }

    /// Creates an exclusion flow spec wrapping {@code body} around {@code floats}.
    public static ExclusionFlowSpec of(WidgetSpec body, FloatingItem... floats) {
        return new ExclusionFlowSpec(WidgetModifiers.EMPTY, body, List.of(floats));
    }

    /// Creates an exclusion flow spec wrapping {@code body} around {@code floats}.
    public static ExclusionFlowSpec of(WidgetSpec body, List<FloatingItem> floats) {
        return new ExclusionFlowSpec(WidgetModifiers.EMPTY, body, List.copyOf(floats));
    }

    @Override
    protected ExclusionFlowSpec withModifiers(WidgetModifiers next) {
        return new ExclusionFlowSpec(next, body, floats);
    }

    /// Returns a copy replacing the floating items list.
    public ExclusionFlowSpec floats(FloatingItem... items) {
        return floats(List.of(items));
    }

    /// Returns a copy replacing the floating items list from a snapshot.
    public ExclusionFlowSpec floats(List<FloatingItem> items) {
        return new ExclusionFlowSpec(modifiers, body, List.copyOf(items));
    }

    @Override
    protected Widget createWidget() {
        return ExclusionFlow.of(body, floats);
    }
}
