package org.glavo.oruto.spi.ime;

import org.jetbrains.annotations.*;
import java.util.Objects;

/// Keyboard purpose and editing hints. Passwords always disable learning hints.
@NotNullByDefault
public record IMEInputOptions(IMEInputMode mode, boolean multiline, boolean autocorrect, boolean autocapitalize) {
    /// Normalizes sensitive input regardless of the requested flags.
    public IMEInputOptions {
        if (Objects.requireNonNull(mode) == IMEInputMode.PASSWORD) {
            autocorrect = false;
            autocapitalize = false;
        }
    }

    /// Single-line defaults for the requested purpose.
    public static IMEInputOptions of(IMEInputMode mode) {
        boolean prose = mode == IMEInputMode.TEXT || mode == IMEInputMode.SEARCH;
        return new IMEInputOptions(mode, false, prose, prose);
    }

    /// Changes line handling.
    public IMEInputOptions withMultiline(boolean value) {
        return new IMEInputOptions(mode, value, autocorrect, autocapitalize);
    }

    /// Changes spelling correction.
    public IMEInputOptions withAutocorrect(boolean value) {
        return new IMEInputOptions(mode, multiline, value, autocapitalize);
    }

    /// Changes automatic capitalization.
    public IMEInputOptions withAutocapitalize(boolean value) {
        return new IMEInputOptions(mode, multiline, autocorrect, value);
    }
}
