package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import java.util.List;

/// An executable command and its searchable metadata.
@SuppressWarnings("exports")
@NotNullByDefault
public record CommandItem(String id,
        String label,
        @Nullable String description,
        @Nullable String group,
        @Nullable String shortcut,
        @Nullable StandardIcon icon,
        @Unmodifiable List<String> keywords,
        boolean disabled,
        Runnable action) {
    /// Snapshots alternate search terms.
    public CommandItem { keywords = List.copyOf(keywords); }
    /// Creates a named action.
    public static CommandItem of(String id, String label, Runnable action) { return of(id, label, null, action); }
    /// Includes a display shortcut.
    public static CommandItem of(String id, String label, @Nullable String shortcut, Runnable action) {
        return new CommandItem(id, label, null, null, shortcut, null, List.of(), false, action);
    }
    /// Supplies alternate search terms.
    public CommandItem withKeywords(String... values) { return withKeywords(List.of(values)); }
    /// Returns a copy with updated description status.
    public CommandItem withDescription(@Nullable String description) {
        return new CommandItem(id, label, description, group, shortcut, icon, keywords, disabled, action);
    }
    /// Returns a copy with updated group status.
    public CommandItem withGroup(@Nullable String group) {
        return new CommandItem(id, label, description, group, shortcut, icon, keywords, disabled, action);
    }
    /// Returns a copy with updated shortcut status.
    public CommandItem withShortcut(@Nullable String shortcut) {
        return new CommandItem(id, label, description, group, shortcut, icon, keywords, disabled, action);
    }
    /// Returns a copy with updated icon status.
    public CommandItem withIcon(@Nullable StandardIcon icon) {
        return new CommandItem(id, label, description, group, shortcut, icon, keywords, disabled, action);
    }
    /// Returns a copy with updated keywords status.
    public CommandItem withKeywords(@Unmodifiable List<String> keywords) {
        return new CommandItem(id, label, description, group, shortcut, icon, keywords, disabled, action);
    }
    /// Returns a copy with updated disabled status.
    public CommandItem withDisabled(boolean disabled) {
        return new CommandItem(id, label, description, group, shortcut, icon, keywords, disabled, action);
    }
}
