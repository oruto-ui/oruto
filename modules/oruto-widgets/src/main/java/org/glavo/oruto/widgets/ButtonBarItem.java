package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlVariant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable action descriptor rendered inside a multi-role {@link ButtonBarWidget}.
@NotNullByDefault
public record ButtonBarItem(
        String id,
        String label,
        ActionRole role,
        @Nullable Runnable onAction,
        @Nullable ReadableBooleanSignal disabled,
        @Nullable ControlVariant variantOverride
) {
    /// Validates required fields.
    public ButtonBarItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(role, "role");
    }

    /// Creates a primary affirmative action item.
    public static ButtonBarItem primary(String label, @Nullable Runnable onAction) {
        return new ButtonBarItem(label, label, ActionRole.PRIMARY, onAction, null, null);
    }

    /// Creates a cancellation action item.
    public static ButtonBarItem cancel(String label, @Nullable Runnable onAction) {
        return new ButtonBarItem(label, label, ActionRole.CANCEL, onAction, null, null);
    }

    /// Creates a destructive confirmation action item.
    public static ButtonBarItem destructive(String label, @Nullable Runnable onAction) {
        return new ButtonBarItem(label, label, ActionRole.DESTRUCTIVE, onAction, null, null);
    }

    /// Creates an alternative non-destructive action item.
    public static ButtonBarItem secondary(String label, @Nullable Runnable onAction) {
        return new ButtonBarItem(label, label, ActionRole.SECONDARY, onAction, null, null);
    }

    /// Creates an apply action item.
    public static ButtonBarItem apply(String label, @Nullable Runnable onAction) {
        return new ButtonBarItem(label, label, ActionRole.APPLY, onAction, null, null);
    }

    /// Creates a contextual help action item.
    public static ButtonBarItem help(String label, @Nullable Runnable onAction) {
        return new ButtonBarItem(label, label, ActionRole.HELP, onAction, null, null);
    }

    /// Returns a copy with an explicit stable identifier.
    public ButtonBarItem withId(String nextId) {
        return new ButtonBarItem(nextId, label, role, onAction, disabled, variantOverride);
    }

    /// Returns a copy binding a zero-boxing reactive disabled signal.
    public ButtonBarItem withDisabled(@Nullable ReadableBooleanSignal signal) {
        return new ButtonBarItem(id, label, role, onAction, signal, variantOverride);
    }

    /// Returns a copy overriding the role-derived visual variant.
    public ButtonBarItem withVariant(@Nullable ControlVariant variant) {
        return new ButtonBarItem(id, label, role, onAction, disabled, variant);
    }
}
