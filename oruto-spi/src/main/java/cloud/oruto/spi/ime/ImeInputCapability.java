package cloud.oruto.spi.ime;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional composition service on the platform thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface ImeInputCapability {
    /// Password mode disables composition and learning.
    void setActive(boolean active, ImeInputMode mode);

    /// Positions the candidate and composition windows.
    void updateAnchor(ImeAnchor anchor);

    /// Abandons any pending text.
    void cancelComposition();

    /// Replaces the platform event sink.
    void setListener(@Nullable Consumer<ImeEvent> listener);
}
