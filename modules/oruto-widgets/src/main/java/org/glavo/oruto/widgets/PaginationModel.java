package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Pure deterministic slot calculation for {@link Pagination} and {@link PaginationWidget}.
///
/// Guarantees that an {@link Ellipsis} never collapses a single hidden page (for example,
/// {@code 1 ... 3} always expands to {@code 1 2 3}) and clamps out-of-range page numbers cleanly.
@NotNullByDefault
public final class PaginationModel {
    /// One rendered entry inside a pagination bar.
    @NotNullByDefault
    public sealed interface PageSlot permits PageNumber, Ellipsis {}

    /// Selectable 1-based page button slot.
    ///
    /// @param page 1-based page index
    @NotNullByDefault
    public record PageNumber(int page) implements PageSlot {}

    /// Collapsed range separator representing two or more hidden pages.
    @NotNullByDefault
    public enum Ellipsis implements PageSlot {
        /// Shared singleton ellipsis token.
        INSTANCE
    }

    /// Utility container only.
    private PaginationModel() {}

    /// Computes ordered {@link PageSlot}s for a 1-based {@code currentPage} across {@code totalPages}.
    ///
    /// @param totalPages    total number of pages (values below {@code 1} clamp to {@code 1})
    /// @param currentPage   1-based active page (clamped to {@code [1, max(1, totalPages)]})
    /// @param siblingCount  number of pages pinned directly on each side of {@code currentPage}
    /// @param boundaryCount number of pages pinned at the leading and trailing ends
    /// @return immutable ordered sequence of page numbers and non-trivial ellipses
    public static @Unmodifiable List<PageSlot> computeSlots(int totalPages, int currentPage,
                                                            int siblingCount, int boundaryCount) {
        int total = Math.max(1, totalPages);
        int current = Math.clamp(currentPage, 1, total);
        int siblings = Math.max(0, siblingCount);
        int boundaries = Math.max(0, boundaryCount);

        // When boundaries, siblings, current page, and two single-page bridge slots cover everything, show all pages.
        int maxDirect = boundaries * 2 + siblings * 2 + 3;
        if (total <= maxDirect) {
            var all = new ArrayList<PageSlot>(total);
            for (int p = 1; p <= total; p++) all.add(new PageNumber(p));
            return List.copyOf(all);
        }

        int leftSibling = Math.max(current - siblings, boundaries + 1);
        int rightSibling = Math.min(current + siblings, total - boundaries);

        // Ensure a stable window near the start or end edges without jumping bar width wildly.
        int edgeSpan = boundaries + siblings * 2 + 2;
        if (current <= boundaries + siblings + 2) {
            leftSibling = boundaries + 1;
            rightSibling = Math.min(total - boundaries, edgeSpan);
        } else if (current >= total - boundaries - siblings - 1) {
            rightSibling = total - boundaries;
            leftSibling = Math.max(boundaries + 1, total - edgeSpan + 1);
        }

        boolean showLeftEllipsis = leftSibling > boundaries + 2;
        boolean showRightEllipsis = rightSibling < total - boundaries - 1;

        var slots = new ArrayList<PageSlot>(maxDirect + 2);
        for (int p = 1; p <= Math.min(boundaries, total); p++) {
            slots.add(new PageNumber(p));
        }

        if (showLeftEllipsis) {
            slots.add(Ellipsis.INSTANCE);
        } else {
            for (int p = boundaries + 1; p < leftSibling; p++) {
                slots.add(new PageNumber(p));
            }
        }

        for (int p = leftSibling; p <= rightSibling; p++) {
            if (p > boundaries && p <= total - boundaries) {
                slots.add(new PageNumber(p));
            }
        }

        if (showRightEllipsis) {
            slots.add(Ellipsis.INSTANCE);
        } else {
            for (int p = rightSibling + 1; p <= total - boundaries; p++) {
                slots.add(new PageNumber(p));
            }
        }

        for (int p = Math.max(boundaries + 1, total - boundaries + 1); p <= total; p++) {
            slots.add(new PageNumber(p));
        }

        return List.copyOf(slots);
    }
}
