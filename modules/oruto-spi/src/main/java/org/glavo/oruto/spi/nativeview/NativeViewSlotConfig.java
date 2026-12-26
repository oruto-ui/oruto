package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.*;
/// Child label and background preference.
@NotNullByDefault
@SuppressWarnings("exports")
public record NativeViewSlotConfig(String label, boolean transparentBackground) {
    /// Requires a diagnostic name.
    public NativeViewSlotConfig { java.util.Objects.requireNonNull(label); }
}
