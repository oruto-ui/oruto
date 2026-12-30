package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.theme.ActionRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable action descriptor for an asynchronous typed {@link DialogWidget}.
@NotNullByDefault
public record DialogAction<R extends @Nullable Object>(
        String id,
        String label,
        ActionRole role,
        Supplier<@Nullable R> resultSupplier,
        @Nullable ReadableBooleanSignal disabled,
        boolean closesDialog,
        @Nullable Runnable onTrigger
) {
    /// Validates required fields.
    public DialogAction {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(resultSupplier, "resultSupplier");
    }

    /// Creates a closing action that resolves the dialog with {@code constantResult}.
    public static <R extends @Nullable Object> DialogAction<R> of(
            String label,
            ActionRole role,
            @Nullable R constantResult
    ) {
        return new DialogAction<>(label, label, role, () -> constantResult, null, true, null);
    }

    /// Creates a closing action that computes its result on the UI thread when activated.
    public static <R extends @Nullable Object> DialogAction<R> of(
            String label,
            ActionRole role,
            Supplier<@Nullable R> supplier
    ) {
        return new DialogAction<>(label, label, role,
                Objects.requireNonNull(supplier, "supplier"), null, true, null);
    }

    /// Creates a cancellation action that resolves the dialog to {@code Optional.empty()}.
    public static <R extends @Nullable Object> DialogAction<R> cancel(String label) {
        return new DialogAction<>(label, label, ActionRole.CANCEL, () -> null, null, true, null);
    }

    /// Creates a non-closing action (for example, {@code APPLY} or {@code HELP}) that executes a side effect.
    public static <R extends @Nullable Object> DialogAction<R> nonClosing(
            String label,
            ActionRole role,
            Runnable sideEffect
    ) {
        return new DialogAction<>(label, label, role, () -> null, null, false,
                Objects.requireNonNull(sideEffect, "sideEffect"));
    }

    /// Returns a copy with an explicit stable identifier.
    public DialogAction<R> withId(String nextId) {
        return new DialogAction<>(nextId, label, role, resultSupplier, disabled, closesDialog, onTrigger);
    }

    /// Returns a copy binding a zero-boxing reactive disabled signal.
    public DialogAction<R> withDisabled(@Nullable ReadableBooleanSignal signal) {
        return new DialogAction<>(id, label, role, resultSupplier, signal, closesDialog, onTrigger);
    }

    /// Returns a copy attaching an auxiliary trigger callback.
    public DialogAction<R> withOnTrigger(@Nullable Runnable callback) {
        return new DialogAction<>(id, label, role, resultSupplier, disabled, closesDialog, callback);
    }
}
