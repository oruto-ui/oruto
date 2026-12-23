package cloud.oruto.core.component;

import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;

/// Identity key for a widget extension slot.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PropertyKey<T> {
    /// Process-wide sparse slot allocator.
    private static final AtomicInteger NEXT = new AtomicInteger();
    /// Stable slot index.
    private final int index = NEXT.getAndIncrement();

    /// Creates a new independent key.
    public PropertyKey() {}

    /// Numeric identity independent of insertion order on any widget.
    public int index() {
        return index;
    }
}
