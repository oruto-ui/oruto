package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link EmptyStateWidget}.
@NotNullByDefault
public final class EmptyState extends AbstractWidgetSpec<EmptyState> {
    /// Heading title text.
    private final String title;
    /// Optional supporting description text.
    private final @Nullable String description;
    /// Optional standard icon.
    private final @Nullable StandardIcon icon;
    /// Optional custom graphic spec overriding {@link #icon}.
    private final @Nullable WidgetSpec graphic;
    /// Optional primary action spec.
    private final @Nullable WidgetSpec primaryAction;
    /// Optional secondary action spec.
    private final @Nullable WidgetSpec secondaryAction;
    /// Optional compact mode toggle.
    private final @Nullable Boolean compact;

    /// Full immutable constructor.
    private EmptyState(WidgetModifiers modifiers, String title, @Nullable String description,
                       @Nullable StandardIcon icon, @Nullable WidgetSpec graphic,
                       @Nullable WidgetSpec primaryAction, @Nullable WidgetSpec secondaryAction,
                       @Nullable Boolean compact) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.description = description;
        this.icon = icon;
        this.graphic = graphic;
        this.primaryAction = primaryAction;
        this.secondaryAction = secondaryAction;
        this.compact = compact;
    }

    /// Creates an empty state with {@code title}.
    public static EmptyState of(String title) {
        return new EmptyState(WidgetModifiers.EMPTY, title, null, null, null, null, null, null);
    }

    /// Creates an empty state with {@code title} and {@code description}.
    public static EmptyState of(String title, String description) {
        return new EmptyState(WidgetModifiers.EMPTY, title, Objects.requireNonNull(description, "description"),
                null, null, null, null, null);
    }

    /// Returns a copy setting the supporting description text.
    public EmptyState description(@Nullable String value) {
        return new EmptyState(modifiers, title, value, icon, graphic, primaryAction, secondaryAction, compact);
    }

    /// Returns a copy showing a standard icon badge above the title.
    public EmptyState icon(@Nullable StandardIcon value) {
        return new EmptyState(modifiers, title, description, value, graphic, primaryAction, secondaryAction, compact);
    }

    /// Returns a copy displaying a custom graphic spec above the title.
    public EmptyState graphic(@Nullable WidgetSpec value) {
        return new EmptyState(modifiers, title, description, icon, value, primaryAction, secondaryAction, compact);
    }

    /// Returns a copy attaching a primary call-to-action spec.
    public EmptyState primaryAction(@Nullable WidgetSpec value) {
        return new EmptyState(modifiers, title, description, icon, graphic, value, secondaryAction, compact);
    }

    /// Returns a copy attaching a secondary call-to-action spec.
    public EmptyState secondaryAction(@Nullable WidgetSpec value) {
        return new EmptyState(modifiers, title, description, icon, graphic, primaryAction, value, compact);
    }

    /// Returns a copy enabling or disabling compact spacing.
    public EmptyState compact(boolean enabled) {
        return new EmptyState(modifiers, title, description, icon, graphic, primaryAction, secondaryAction, enabled);
    }

    @Override
    protected EmptyState withModifiers(WidgetModifiers next) {
        return new EmptyState(next, title, description, icon, graphic, primaryAction, secondaryAction, compact);
    }

    @Override
    protected Widget createWidget() {
        var widget = description != null ? EmptyStateWidget.of(title, description) : EmptyStateWidget.of(title);
        if (icon != null) widget.icon(icon);
        if (graphic != null) widget.graphic(graphic.materialize());
        if (primaryAction != null) widget.primaryAction(primaryAction.materialize());
        if (secondaryAction != null) widget.secondaryAction(secondaryAction.materialize());
        if (compact != null) widget.compact(compact);
        return widget;
    }
}
