package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared commit/rollback contract for transactional dialogs, forms, and editable table rows.
@NotNullByDefault
public interface EditableTransaction {
    /// Begins an editing session (capturing or preserving the baseline for subsequent rollback).
    void beginEdit();

    /// Validates and commits pending changes; returns {@code true} when committed.
    boolean commitEdit();

    /// Cancels pending changes and restores baseline values.
    void cancelEdit();

    /// Reactive dirty flag indicating whether uncommitted edits exist.
    ReadableBooleanSignal dirty();
}
