package org.glavo.oruto.core.host;

import java.util.Objects;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.storage.LocalStorageCapability;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Helper resolving a host's {@link StorageCapability} with fallback to {@link LocalStorageCapability}.
@NotNullByDefault
public final class HostStorage {
    /// Static helper only.
    private HostStorage() {}

    /// Returns the host's native {@link StorageCapability} if exposed, otherwise adapts an installed
    /// {@link FileDialogCapability} via {@link LocalStorageCapability}, or returns {@code null} when neither exists.
    public static @Nullable StorageCapability resolve(PlatformHost host) {
        Objects.requireNonNull(host, "host");
        @Nullable StorageCapability storage = host.queryCapability(StorageCapability.class);
        if (storage != null) return storage;
        @Nullable FileDialogCapability dialogs = host.queryCapability(FileDialogCapability.class);
        return dialogs == null ? null : new LocalStorageCapability(dialogs);
    }

    /// Returns the supplied native {@link StorageCapability}, or adapts {@code dialogs} when non-null.
    public static @Nullable StorageCapability resolve(@Nullable StorageCapability storage,
                                                      @Nullable FileDialogCapability dialogs) {
        if (storage != null) return storage;
        return dialogs == null ? null : new LocalStorageCapability(dialogs);
    }
}
