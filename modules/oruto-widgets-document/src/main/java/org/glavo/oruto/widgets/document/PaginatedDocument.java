package org.glavo.oruto.widgets.document;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable pagination result pairing source document revision and setup with concrete {@link DocumentPage}s.
@NotNullByDefault
public record PaginatedDocument(
        long documentRevision,
        PageSetup setup,
        @Unmodifiable List<DocumentPage> pages
) {
    /// Validates and snapshots pages.
    public PaginatedDocument {
        Objects.requireNonNull(setup, "setup");
        pages = List.copyOf(Objects.requireNonNull(pages, "pages"));
    }

    /// Total number of paginated sheets.
    public int pageCount() { return pages.size(); }
}
