package cloud.oruto.spi.host;

import cloud.oruto.base.geometry.Size;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Initial logical window size and host-managed frame preferences.
@SuppressWarnings("exports")
@NotNullByDefault
public record WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated) {
    /// Requires a title and size.
    public WindowDescriptor {
        Objects.requireNonNull(title);
        Objects.requireNonNull(initialLogicalSize);
    }
}
