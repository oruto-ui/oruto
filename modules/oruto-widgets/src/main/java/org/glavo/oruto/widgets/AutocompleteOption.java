package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.widgets.icon.StandardIcon;

/// A selectable value with optional grouping and presentation.
@SuppressWarnings("exports")
@NotNullByDefault
public record AutocompleteOption<T>(T value,
        String label,
        @Nullable String description,
        @Nullable String group,
        @Nullable StandardIcon icon,
        boolean disabled) {
    /// Creates a labeled option.
    public static <T> AutocompleteOption<T> of(T value, String label) { return of(value, label, null); }
    /// Adds explanatory copy.
    public static <T> AutocompleteOption<T> of(T value, String label, @Nullable String description) {
        return new AutocompleteOption<>(value, label, description, null, null, false);
    }
    /// Places the option under a heading.
    public static <T> AutocompleteOption<T> grouped(T value, String label, String group) {
        return of(value, label).withGroup(group);
    }
    /// Returns a copy with updated description status.
    public AutocompleteOption<T> withDescription(@Nullable String description) {
        return new AutocompleteOption<>(value, label, description, group, icon, disabled);
    }
    /// Returns a copy with updated group status.
    public AutocompleteOption<T> withGroup(@Nullable String group) {
        return new AutocompleteOption<>(value, label, description, group, icon, disabled);
    }
    /// Returns a copy with updated icon status.
    public AutocompleteOption<T> withIcon(@Nullable StandardIcon icon) {
        return new AutocompleteOption<>(value, label, description, group, icon, disabled);
    }
    /// Returns a copy with updated disabled status.
    public AutocompleteOption<T> withDisabled(boolean disabled) {
        return new AutocompleteOption<>(value, label, description, group, icon, disabled);
    }
}
