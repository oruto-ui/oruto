package org.glavo.oruto.widgets.editor;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Computes line decorations against an immutable snapshot.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface LineHighlighter {
    /// Returns spans in paint order. Later spans take priority.
    @Unmodifiable List<HighlightSpan> highlight(DocumentSnapshot snapshot, int lineIndex);
}
