package org.glavo.oruto.spi.a11y;

import org.jetbrains.annotations.NotNullByDefault;

/// Accessible node purpose.
@NotNullByDefault
public enum A11yRole {
    /// Top-level surface.
    WINDOW,
    /// Related elements.
    GROUP,
    /// Named content area.
    REGION,
    /// Invokable command.
    BUTTON,
    /// Navigational hyperlink.
    LINK,
    /// Static content.
    TEXT,
    /// Editable text.
    TEXT_FIELD,
    /// Numeric range or thumb.
    SLIDER,
    /// Indexed item container.
    LIST,
    /// Individual list entry.
    LIST_ITEM,
    /// Dialog surface.
    DIALOG,
    /// Content announced on change.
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
    /// Contextual help.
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
