package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative page navigation bar specification backed by {@link PaginationWidget}.
@NotNullByDefault
public final class Pagination extends AbstractWidgetSpec<Pagination> {
    /// Fixed total page count when not driven by {@link #totalPagesSignal}.
    private final int totalPages;
    /// Optional reactive total page count signal.
    private final @Nullable ReadableIntSignal totalPagesSignal;
    /// Initial 1-based page in uncontrolled mode.
    private final int initialPage;
    /// Optional controlled 1-based current page signal.
    private final @Nullable ReadableIntSignal currentPage;
    /// Optional page change listener.
    private final @Nullable IntConsumer onPageChange;
    /// Adjacent sibling buttons shown on each side of the current page.
    private final int siblingCount;
    /// Pinned boundary buttons shown at start and end.
    private final int boundaryCount;
    /// Whether First and Last jump buttons are rendered.
    private final boolean showFirstLast;
    /// Whether compact {@code < 5 / 20 >} formatting is used.
    private final boolean compact;
    /// Optional page-size selector choices.
    private final @Nullable @Unmodifiable List<Integer> pageSizeOptions;
    /// Optional reactive page-size signal.
    private final @Nullable ReadableIntSignal pageSize;
    /// Optional page-size change callback.
    private final @Nullable IntConsumer onPageSizeChange;
    /// Control sizing tier.
    private final ControlSize size;

    /// Constructs an immutable pagination spec.
    private Pagination(WidgetModifiers modifiers,
                       int totalPages, @Nullable ReadableIntSignal totalPagesSignal,
                       int initialPage, @Nullable ReadableIntSignal currentPage,
                       @Nullable IntConsumer onPageChange,
                       int siblingCount, int boundaryCount,
                       boolean showFirstLast, boolean compact,
                       @Nullable @Unmodifiable List<Integer> pageSizeOptions,
                       @Nullable ReadableIntSignal pageSize,
                       @Nullable IntConsumer onPageSizeChange,
                       ControlSize size) {
        super(modifiers);
        this.totalPages = Math.max(1, totalPages);
        this.totalPagesSignal = totalPagesSignal;
        this.initialPage = Math.max(1, initialPage);
        this.currentPage = currentPage;
        this.onPageChange = onPageChange;
        this.siblingCount = Math.max(0, siblingCount);
        this.boundaryCount = Math.max(0, boundaryCount);
        this.showFirstLast = showFirstLast;
        this.compact = compact;
        this.pageSizeOptions = pageSizeOptions;
        this.pageSize = pageSize;
        this.onPageSizeChange = onPageSizeChange;
        this.size = Objects.requireNonNull(size, "size");
    }

    /// Creates an uncontrolled pagination spec with fixed {@code totalPages}.
    public static Pagination of(int totalPages, int initialPage) {
        return new Pagination(WidgetModifiers.EMPTY, totalPages, null, initialPage, null, null,
                1, 1, false, false, null, null, null, ControlSize.S);
    }

    /// Creates a controlled pagination spec with fixed {@code totalPages}.
    public static Pagination of(int totalPages, ReadableIntSignal currentPage, IntConsumer onPageChange) {
        return new Pagination(WidgetModifiers.EMPTY, totalPages, null, 1,
                Objects.requireNonNull(currentPage, "currentPage"),
                Objects.requireNonNull(onPageChange, "onPageChange"),
                1, 1, false, false, null, null, null, ControlSize.S);
    }

    /// Creates a controlled pagination spec with reactive {@code totalPages}.
    public static Pagination of(ReadableIntSignal totalPages, ReadableIntSignal currentPage,
                                IntConsumer onPageChange) {
        return new Pagination(WidgetModifiers.EMPTY, 1, Objects.requireNonNull(totalPages, "totalPages"),
                1, Objects.requireNonNull(currentPage, "currentPage"),
                Objects.requireNonNull(onPageChange, "onPageChange"),
                1, 1, false, false, null, null, null, ControlSize.S);
    }

    /// Sets sibling page buttons shown immediately around the active page (default {@code 1}).
    public Pagination siblingCount(int value) {
        return new Pagination(modifiers, totalPages, totalPagesSignal, initialPage, currentPage, onPageChange,
                value, boundaryCount, showFirstLast, compact, pageSizeOptions, pageSize, onPageSizeChange, size);
    }

    /// Sets pinned boundary page buttons shown at both ends (default {@code 1}).
    public Pagination boundaryCount(int value) {
        return new Pagination(modifiers, totalPages, totalPagesSignal, initialPage, currentPage, onPageChange,
                siblingCount, value, showFirstLast, compact, pageSizeOptions, pageSize, onPageSizeChange, size);
    }

    /// Shows or hides First and Last jump buttons (default {@code false}).
    public Pagination showFirstLast(boolean value) {
        return new Pagination(modifiers, totalPages, totalPagesSignal, initialPage, currentPage, onPageChange,
                siblingCount, boundaryCount, value, compact, pageSizeOptions, pageSize, onPageSizeChange, size);
    }

    /// Enables compact {@code < 5 / 20 >} presentation for narrow viewports (default {@code false}).
    public Pagination compact(boolean value) {
        return new Pagination(modifiers, totalPages, totalPagesSignal, initialPage, currentPage, onPageChange,
                siblingCount, boundaryCount, showFirstLast, value, pageSizeOptions, pageSize, onPageSizeChange, size);
    }

    /// Attaches an optional trailing page-size selector.
    public Pagination pageSizeOptions(@Nullable List<Integer> options,
                                      @Nullable ReadableIntSignal currentSize,
                                      @Nullable IntConsumer onSizeChange) {
        return new Pagination(modifiers, totalPages, totalPagesSignal, initialPage, currentPage, onPageChange,
                siblingCount, boundaryCount, showFirstLast, compact,
                options == null ? null : List.copyOf(options), currentSize, onSizeChange, size);
    }

    /// Attaches a page change listener (useful in uncontrolled mode).
    public Pagination onPageChange(@Nullable IntConsumer listener) {
        return new Pagination(modifiers, totalPages, totalPagesSignal, initialPage, currentPage, listener,
                siblingCount, boundaryCount, showFirstLast, compact, pageSizeOptions, pageSize, onPageSizeChange, size);
    }

    /// Sets button size tier.
    public Pagination size(ControlSize value) {
        return new Pagination(modifiers, totalPages, totalPagesSignal, initialPage, currentPage, onPageChange,
                siblingCount, boundaryCount, showFirstLast, compact, pageSizeOptions, pageSize, onPageSizeChange,
                Objects.requireNonNull(value, "value"));
    }

    @Override
    protected Pagination withModifiers(WidgetModifiers next) {
        return new Pagination(next, totalPages, totalPagesSignal, initialPage, currentPage, onPageChange,
                siblingCount, boundaryCount, showFirstLast, compact, pageSizeOptions, pageSize, onPageSizeChange, size);
    }

    @Override
    protected Widget createWidget() {
        PaginationWidget widget;
        if (totalPagesSignal != null) {
            widget = PaginationWidget.of(totalPagesSignal, Objects.requireNonNull(currentPage),
                    Objects.requireNonNullElse(onPageChange, _ -> {}));
        } else if (currentPage != null) {
            widget = PaginationWidget.of(totalPages, currentPage,
                    Objects.requireNonNullElse(onPageChange, _ -> {}));
        } else {
            widget = PaginationWidget.of(totalPages, initialPage);
            if (onPageChange != null) widget.onPageChange(onPageChange);
        }
        return widget.siblingCount(siblingCount)
                .boundaryCount(boundaryCount)
                .showFirstLast(showFirstLast)
                .compact(compact)
                .pageSizeOptions(pageSizeOptions, pageSize, onPageSizeChange)
                .size(size);
    }
}
