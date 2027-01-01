package org.glavo.oruto.widgets.filechooser;

import org.jetbrains.annotations.NotNullByDefault;

/// Policy governing whether {@link FileDialogHostWidget} delegates to a host dialog or injects an in-app chooser.
@NotNullByDefault
public enum FileDialogPolicy {
    /// Delegates to an outer {@code Environment.FILE_DIALOG} when present, falling back to the in-app chooser otherwise.
    NATIVE_WITH_FALLBACK,
    /// Always overrides {@code Environment.FILE_DIALOG} with the in-app chooser modal.
    BUILT_IN,
    /// Never overrides {@code Environment.FILE_DIALOG}.
    NATIVE_ONLY
}
