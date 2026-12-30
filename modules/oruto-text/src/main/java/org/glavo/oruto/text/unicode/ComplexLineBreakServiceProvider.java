package org.glavo.oruto.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// {@link java.util.ServiceLoader} SPI for pluggable complex-script line-breaking dictionaries
/// (such as large statistical Thai, Lao, Khmer, or Myanmar segmenters).
@NotNullByDefault
public interface ComplexLineBreakServiceProvider {
    /// Selection priority when multiple providers are present (higher wins).
    default int priority() {
        return 0;
    }

    /// Creates or returns a reusable {@link ComplexLineBreakProvider}.
    ComplexLineBreakProvider create();
}
