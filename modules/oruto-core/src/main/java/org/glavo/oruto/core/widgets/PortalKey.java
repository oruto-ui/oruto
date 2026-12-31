package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Identity-compared named slot key pairing {@link Portal} declarations with a {@link PortalTarget}.
@NotNullByDefault
public final class PortalKey {
    /// Human-readable label included in diagnostics and {@link #toString()}.
    private final String debugName;

    /// Constructs a distinct identity-compared key.
    private PortalKey(String debugName) {
        this.debugName = Objects.requireNonNull(debugName, "debugName");
    }

    /// Creates a new distinct portal slot key with the supplied diagnostic name.
    public static PortalKey of(String debugName) {
        return new PortalKey(debugName);
    }

    /// Returns the diagnostic name supplied when this key was created.
    public String debugName() {
        return debugName;
    }

    @Override
    public String toString() {
        return "PortalKey(" + debugName + ")";
    }
}
