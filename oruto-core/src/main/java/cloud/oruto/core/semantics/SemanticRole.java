package cloud.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// The meaning of a published widget or part.
@SuppressWarnings("exports")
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
    LIVE_REGION
}
