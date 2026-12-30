package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link EmptyStateWidget}.
@NotNullByDefault
public final class EmptyState extends AbstractWidgetSpec<EmptyState> {
    /// Heading title text.
    private final String title;
    /// Optional supporting description text.
    private final @Nullable String description;

    /// Full immutable constructor.
    private EmptyState(WidgetModifiers modifiers, String title, @Nullable String description) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.description = description;
    }

    /// Creates an empty state with {@code title}.
    public static EmptyState of(String title) {
        return new EmptyState(WidgetModifiers.EMPTY, title, null);
    }

    /// Creates an empty state with {@code title} and {@code description}.
    public static EmptyState of(String title, String description) {
        return new EmptyState(WidgetModifiers.EMPTY, title, Objects.requireNonNull(description, "description"));
    }

    @Override
    protected EmptyState withModifiers(WidgetModifiers next) {
        return new EmptyState(next, title, description);
    }

    @Override
    protected Widget createWidget() {
        return description != null ? EmptyStateWidget.of(title, description) : EmptyStateWidget.of(title);
    }
}
