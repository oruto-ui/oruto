package org.glavo.oruto.spi.ime;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional composition service on the platform thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ImeInputCapability {
    /// Password mode disables composition and learning.
    void setActive(boolean active, ImeInputMode mode);

    /// Whether this connection accepts a bounded snapshot of committed text.
    default boolean needsSurroundingText() { return false; }

    /// Supplies a document slice and slice-relative UTF-16 selection. Never used for passwords.
    default void updateSurroundingText(String text, int documentOffset, int start, int end) {}

    /// Positions the candidate and composition windows.
    void updateAnchor(ImeAnchor anchor);

    /// Abandons any pending text.
    void cancelComposition();

    /// Replaces the platform event sink.
    void setListener(@Nullable Consumer<ImeEvent> listener);

    /// Applies editing hints when supported by the platform.
    default void setActive(boolean active, ImeInputOptions options) {
        setActive(active, options.mode());
    }
}
