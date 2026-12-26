package org.glavo.oruto.spi.dialog;

import org.jetbrains.annotations.NotNullByDefault;

/// File picker operation.
@NotNullByDefault
public enum FileDialogMode {
    OPEN_FILE,
    OPEN_MULTIPLE,
    SAVE_FILE,
    SELECT_DIRECTORY
}
