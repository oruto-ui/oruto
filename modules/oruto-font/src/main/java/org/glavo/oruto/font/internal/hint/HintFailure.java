package org.glavo.oruto.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;

/// Internal non-allocating signal to discard the entire tentative outline.
@NotNullByDefault
public final class HintFailure extends RuntimeException {
    /// Shared signal without mutable stack traces or suppressed exceptions.
    static final HintFailure INVALID = new HintFailure();

    /// Only the shared instance is needed.
    private HintFailure() { super(null, null, false, false); }

    /// Checks a bytecode precondition.
    static void check(boolean valid) {
        if (!valid) throw INVALID;
    }

    /// Checks an operand against a logical length, independent of workspace capacity.
    static int checked(int i, int count) {
        check(i >= 0 && i < count);
        return i;
    }
}
