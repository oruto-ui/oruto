package org.glavo.oruto.core.undo;

import org.jetbrains.annotations.NotNullByDefault;

/// Auto-closeable scope representing an open {@link UndoStack} macro without checked exceptions.
@NotNullByDefault
public interface UndoMacroScope extends AutoCloseable {
    /// Closes the macro scope cleanly; repeated calls are ignored.
    @Override void close();
}
