package org.glavo.oruto.widgets.document;

import org.jetbrains.annotations.NotNullByDefault;

/// Display mode for {@link RichDocumentEditor} and {@link RichDocumentEditorWidget}.
@NotNullByDefault
public enum RichDocumentViewMode {
    /// Continuous single-column scrolling document flow.
    PAGELESS,
    /// Discrete virtualized physical sheets with margins, headers, footers, shadows, and zoom.
    PAGINATED
}
