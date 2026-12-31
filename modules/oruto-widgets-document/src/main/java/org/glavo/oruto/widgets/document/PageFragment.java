package org.glavo.oruto.widgets.document;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable semantic slice placed on a single {@link DocumentPage} strictly along line or row boundaries.
@NotNullByDefault
public sealed interface PageFragment
        permits PageFragment.TextFragment,
        PageFragment.CodeFragment,
        PageFragment.TableFragment,
        PageFragment.BlockquoteFragment,
        PageFragment.ImageFragment,
        PageFragment.RuleFragment {
    /// Returns the page-local bounding rectangle occupied by this fragment.
    Rect bounds();

    /// Returns the source block ID.
    DocumentNodeId blockId();

    /// Line-boundary slice {@code [firstLine, endLine)} of a shaped text container block.
    record TextFragment(
            LaidOutBlock.LaidOutText source,
            int firstLine,
            int endLine,
            Rect bounds,
            float contentOffsetY,
            boolean firstFragment
    ) implements PageFragment {
        @Override public DocumentNodeId blockId() { return source.id(); }
    }

    /// Line-boundary slice {@code [firstLine, endLine)} of a fenced code block.
    record CodeFragment(
            LaidOutBlock.LaidOutCode source,
            int firstLine,
            int endLine,
            Rect bounds,
            float contentOffsetY
    ) implements PageFragment {
        @Override public DocumentNodeId blockId() { return source.id(); }
    }

    /// Row-boundary slice {@code [firstRow, endRow)} of a table, optionally repeating header row 0.
    record TableFragment(
            LaidOutBlock.LaidOutTable source,
            int firstRow,
            int endRow,
            boolean repeatHeaderRow,
            Rect bounds
    ) implements PageFragment {
        @Override public DocumentNodeId blockId() { return source.id(); }
    }

    /// Fragmented blockquote wrapper grouping nested child fragments.
    record BlockquoteFragment(
            LaidOutBlock.LaidOutBlockquote source,
            @Unmodifiable List<PageFragment> children,
            Rect bounds
    ) implements PageFragment {
        @Override public DocumentNodeId blockId() { return source.id(); }
    }

    /// Placed image block (inline centered, full-width, or floated).
    record ImageFragment(
            LaidOutBlock.LaidOutImage source,
            Rect bounds
    ) implements PageFragment {
        @Override public DocumentNodeId blockId() { return source.id(); }
    }

    /// Horizontal divider fragment.
    record RuleFragment(
            LaidOutBlock.LaidOutRule source,
            Rect bounds
    ) implements PageFragment {
        @Override public DocumentNodeId blockId() { return source.id(); }
    }
}
