package org.glavo.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// The meaning of a published widget or part.
@NotNullByDefault
public enum SemanticRole {
    /// Root window.
    WINDOW,
    /// Logical grouping.
    GROUP,
    /// Named area.
    REGION,
    /// Activatable button.
    BUTTON,
    /// Navigational hyperlink.
    LINK,
    /// Static text.
    TEXT,
    /// Editable text.
    TEXT_FIELD,
    /// Adjustable range value.
    SLIDER,
    /// Scrollable collection.
    LIST,
    /// Member of a collection.
    LIST_ITEM,
    /// Dialog surface.
    DIALOG,
    /// Region with live updates.
    LIVE_REGION,
    /// Binary or mixed selection.
    CHECKBOX,
    /// Binary setting.
    SWITCH,
    /// Mutually exclusive choice.
    RADIO,
    /// Set of mutually exclusive choices.
    RADIO_GROUP,
    /// Determinate or indeterminate completion.
    PROGRESS_BAR,
    /// Collection of page selectors.
    TAB_LIST,
    /// Selects a page.
    TAB,
    /// Content of the selected page.
    TAB_PANEL,
    /// Trigger for a list of choices.
    COMBO_BOX,
    /// Group of commands.
    MENU,
    /// A command within a menu.
    MENU_ITEM,
    /// Two-dimensional collection.
    GRID,
    /// Selectable grid entry.
    GRID_CELL,
    /// Hierarchical collection.
    TREE,
    /// Hierarchical entry.
    TREE_ITEM,
    /// Tabular collection.
    TABLE,
    /// Column label or sort trigger.
    COLUMN_HEADER,
    /// Table row.
    ROW,
    /// Table data cell.
    CELL,
    /// Adjustable splitter.
    SEPARATOR,
    /// Non-interactive contextual help.
    TOOLTIP,
    /// Polite notification.
    STATUS,
    /// Urgent notification.
    ALERT,
    /// Application command strip.
    MENU_BAR,
    /// Image or video content.
    IMAGE,
    /// A group of related commands and adjustments.
    TOOLBAR
}
