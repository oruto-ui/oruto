package org.glavo.oruto.spi.ime;

import org.jetbrains.annotations.*;
import java.util.Objects;

/// Keyboard purpose and editing hints. Passwords always disable learning hints.
@NotNullByDefault
@SuppressWarnings("exports")
public record ImeInputOptions(ImeInputMode mode, boolean multiline, boolean autocorrect, boolean autocapitalize) {
    /// Normalizes sensitive input regardless of the requested flags.
    public ImeInputOptions {
        if (Objects.requireNonNull(mode) == ImeInputMode.PASSWORD) {
            autocorrect = false;
            autocapitalize = false;
        }
    }

    /// Single-line defaults for the requested purpose.
    public static ImeInputOptions of(ImeInputMode mode) {
        boolean prose = mode == ImeInputMode.TEXT || mode == ImeInputMode.SEARCH;
        return new ImeInputOptions(mode, false, prose, prose);
    }

    /// Changes line handling.
    public ImeInputOptions withMultiline(boolean value) {
        return new ImeInputOptions(mode, value, autocorrect, autocapitalize);
    }

    /// Changes spelling correction.
    public ImeInputOptions withAutocorrect(boolean value) {
        return new ImeInputOptions(mode, multiline, value, autocapitalize);
    }

    /// Changes automatic capitalization.
    public ImeInputOptions withAutocapitalize(boolean value) {
        return new ImeInputOptions(mode, multiline, autocorrect, value);
    }
}
