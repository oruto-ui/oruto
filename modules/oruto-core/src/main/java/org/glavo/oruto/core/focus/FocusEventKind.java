package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;

/// Direct and bubbling focus notifications.
@NotNullByDefault
@SuppressWarnings("exports")
public enum FocusEventKind {
    FOCUS, BLUR, FOCUS_IN, FOCUS_OUT
}
