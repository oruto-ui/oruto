package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Semantic navigation shared by controllers and remotes.
@NotNullByDefault
@SuppressWarnings("exports")
public enum UiNavigationAction {
    /// Move focus upward.
    UP,
    /// Move focus downward.
    DOWN,
    /// Move focus left.
    LEFT,
    /// Move focus right.
    RIGHT,
    /// Activate the selection.
    CONFIRM,
    /// Dismiss or go back.
    CANCEL,
    /// Alternate action.
    SECONDARY,
    /// Additional action.
    TERTIARY,
    /// Previous enabled page.
    PAGE_PREV,
    /// Next enabled page.
    PAGE_NEXT,
    /// Open the main menu.
    MENU,
    /// Open the alternate view.
    VIEW,
    /// Previous stop or one counter-clockwise adjustment.
    STEP_PREV,
    /// Next stop or one clockwise adjustment.
    STEP_NEXT
}
