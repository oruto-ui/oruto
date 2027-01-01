package org.glavo.oruto.theme.fluent2.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Designates which button receives Accent styling and responds to Enter in {@link Fluent2ContentDialogWidget}.
@NotNullByDefault
public enum Fluent2ContentDialogDefaultButton {
    /// No default button.
    NONE,
    /// Primary button is accented and triggered by Enter.
    PRIMARY,
    /// Secondary button is accented and triggered by Enter.
    SECONDARY,
    /// Close button is accented and triggered by Enter.
    CLOSE
}
