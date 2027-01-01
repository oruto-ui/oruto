package org.glavo.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// Operations supported by semantic targets.
@NotNullByDefault
public enum SemanticAction {
    /// Activate the control.
    CLICK,
    /// Perform a secondary long-press activation.
    LONG_CLICK,
    /// Request keyboard focus.
    FOCUS,
    /// Replace editable content.
    SET_TEXT,
    /// Set a numeric value.
    SET_VALUE,
    /// Increase a value by one step.
    INCREMENT,
    /// Decrease a value by one step.
    DECREMENT,
    /// Reveal the target in a scroll ancestor.
    SCROLL_INTO_VIEW,
    /// Realize an indexed virtual row.
    REALIZE_ITEM,
    /// Execute a widget-defined custom action identified by ID.
    CUSTOM
}
