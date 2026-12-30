package org.glavo.oruto.widgets.osk;

import org.jetbrains.annotations.NotNullByDefault;

/// Zero-allocation pass-through input method committing every keystroke directly.
@NotNullByDefault
public final class DirectOSKInputMethod implements OSKInputMethodEngine {
    /// Shared singleton instance.
    public static final DirectOSKInputMethod INSTANCE = new DirectOSKInputMethod();

    /// Stateless singleton.
    private DirectOSKInputMethod() {}

    /// Stable engine identifier.
    @Override public String id() { return "direct"; }

    /// Display label.
    @Override public String displayName() { return "Direct"; }

    /// Commits every input immediately without preedit or candidates.
    @Override public OSKInputState onText(String currentPreedit, String input) {
        return OSKInputState.commit(input);
    }

    /// Leaves deletion to the target text control.
    @Override public OSKInputState onBackspace(String currentPreedit) {
        return OSKInputState.EMPTY;
    }

    /// No candidates exist for direct input.
    @Override public OSKInputState selectCandidate(String currentPreedit, int candidateIndex) {
        return OSKInputState.EMPTY;
    }

    /// Commits any unexpected pending text verbatim.
    @Override public OSKInputState commitPreedit(String currentPreedit) {
        return currentPreedit.isEmpty() ? OSKInputState.EMPTY : OSKInputState.commit(currentPreedit);
    }

    /// Stateless no-op reset.
    @Override public void reset() {}
}
