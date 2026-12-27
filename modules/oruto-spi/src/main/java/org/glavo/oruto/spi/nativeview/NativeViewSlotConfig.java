package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.Objects;

/// Child label, background preference and presentation type.
@NotNullByDefault
@SuppressWarnings("exports")
public record NativeViewSlotConfig(String label, boolean transparentBackground, NativeViewSlotKind kind) {
    /// Requires a diagnostic name and a content type.
    public NativeViewSlotConfig {
        Objects.requireNonNull(label);
        Objects.requireNonNull(kind);
    }

    /// Creates a document slot.
    public NativeViewSlotConfig(String label, boolean transparentBackground) {
        this(label, transparentBackground, NativeViewSlotKind.IFRAME);
    }
}
