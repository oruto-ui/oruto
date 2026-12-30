package org.glavo.oruto.spi.host;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Initial logical window size, host-managed frame preferences, placement policy, role, modality, and optional owner surface.
@NotNullByDefault
public record WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated,
                               WindowInitialPlacement initialPlacement, WindowRole role,
                               WindowModality modality, @Nullable WindowSurface ownerSurface) {
    /// Requires non-null descriptor components.
    public WindowDescriptor {
        Objects.requireNonNull(title);
        Objects.requireNonNull(initialLogicalSize);
        Objects.requireNonNull(initialPlacement);
        Objects.requireNonNull(role);
        Objects.requireNonNull(modality);
    }

    /// Creates a normal modeless descriptor using cursor-display centering by default.
    public WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated) {
        this(title, initialLogicalSize, resizable, decorated, WindowInitialPlacement.CENTER_CURSOR_DISPLAY,
                WindowRole.NORMAL, WindowModality.NONE, null);
    }

    /// Creates a normal modeless descriptor with the specified initial placement policy.
    public WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated,
                            WindowInitialPlacement initialPlacement) {
        this(title, initialLogicalSize, resizable, decorated, initialPlacement,
                WindowRole.NORMAL, WindowModality.NONE, null);
    }

    /// Returns a copy with the requested initial placement policy.
    public WindowDescriptor withInitialPlacement(WindowInitialPlacement placement) {
        return new WindowDescriptor(title, initialLogicalSize, resizable, decorated, placement,
                role, modality, ownerSurface);
    }

    /// Returns a copy with the requested semantic window role.
    public WindowDescriptor withRole(WindowRole role) {
        return new WindowDescriptor(title, initialLogicalSize, resizable, decorated, initialPlacement,
                role, modality, ownerSurface);
    }

    /// Returns a copy with the requested modality scope.
    public WindowDescriptor withModality(WindowModality modality) {
        return new WindowDescriptor(title, initialLogicalSize, resizable, decorated, initialPlacement,
                role, modality, ownerSurface);
    }

    /// Returns a copy with the requested native owner window surface.
    public WindowDescriptor withOwnerSurface(@Nullable WindowSurface ownerSurface) {
        return new WindowDescriptor(title, initialLogicalSize, resizable, decorated, initialPlacement,
                role, modality, ownerSurface);
    }
}
