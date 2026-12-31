package org.glavo.oruto.widgets.document;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable single paginated sheet containing resolved headers, fragmented body slices, and footers.
@NotNullByDefault
public record DocumentPage(
        int pageIndex,
        int pageCount,
        Size logicalSize,
        Rect contentRect,
        @Unmodifiable List<PageFragment> headerFragments,
        @Unmodifiable List<PageFragment> bodyFragments,
        @Unmodifiable List<PageFragment> footerFragments
) {
    /// Defensively snapshots all fragment lists.
    public DocumentPage {
        headerFragments = List.copyOf(headerFragments);
        bodyFragments = List.copyOf(bodyFragments);
        footerFragments = List.copyOf(footerFragments);
    }
}
