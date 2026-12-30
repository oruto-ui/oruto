package org.glavo.oruto.widgets.osk;

import org.jetbrains.annotations.NotNullByDefault;

/// Pluggable pure-Java input method engine supplying composition preedit and candidate lists for {@link OSKKeyboard}.
@NotNullByDefault
public interface OSKInputMethodEngine {
    /// Stable lowercase identifier for this input method engine.
    String id();

    /// Human-readable name displayed when switching input methods.
    String displayName();

    /// Processes a text key press against the current preedit string.
    OSKInputState onText(String currentPreedit, String input);

    /// Processes a backspace press against the current preedit string.
    OSKInputState onBackspace(String currentPreedit);

    /// Commits the candidate at `candidateIndex` for the current preedit string.
    OSKInputState selectCandidate(String currentPreedit, int candidateIndex);

    /// Commits or finalizes any pending preedit string (e.g., on Enter, Space, or focus loss).
    OSKInputState commitPreedit(String currentPreedit);

    /// Clears any internal engine state when dismissed or switching targets.
    void reset();
}
