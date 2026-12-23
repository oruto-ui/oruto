package cloud.oruto.spi.a11y;

import org.jetbrains.annotations.NotNullByDefault;

/// Accessible node purpose.
@SuppressWarnings("exports")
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
    LIVE_REGION
}
