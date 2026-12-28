package org.glavo.oruto.platform.android.internal;

import java.util.function.Consumer;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stores live Android appearance preferences and notifies observers on the platform thread.
@NotNullByDefault
public final class AndroidAppearance implements SystemAppearanceCapability {
    /// Most recent preference snapshot.
    private SystemAppearance current;
    /// Active listener registered by `WindowHostSession`.
    private @Nullable Consumer<SystemAppearance> listener;

    /// Initializes the snapshot from the Activity bridge.
    public AndroidAppearance(SystemAppearance initial) {
        this.current = initial;
    }

    /// Returns the most recent appearance snapshot.
    @Override
    public SystemAppearance currentAppearance() {
        return current;
    }

    /// Installs or clears the appearance listener.
    @Override
    public void setListener(@Nullable Consumer<SystemAppearance> next) {
        listener = next;
    }

    /// Updates the snapshot and notifies the listener when a preference changed.
    public void update(SystemAppearance next) {
        if (current.equals(next)) return;
        current = next;
        if (listener != null) listener.accept(next);
    }
}
