package org.glavo.oruto.core.control;

import org.jetbrains.annotations.NotNullByDefault;

/// Three-state validation outcome guiding live input filtering and blur-time fixup.
@NotNullByDefault
public enum ValidationState {
    /// Input cannot lead to a valid value; edit should be rejected immediately.
    INVALID,
    /// Input is an incomplete valid prefix (for example, `"-"`, `"12."`, or `"192.168."`).
    INTERMEDIATE,
    /// Input is complete and satisfies all validation rules.
    ACCEPTABLE
}
