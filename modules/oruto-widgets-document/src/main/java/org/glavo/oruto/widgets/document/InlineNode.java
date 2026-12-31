package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable inline content element inside a {@link DocumentBlock.TextContainerBlock}.
@NotNullByDefault
public sealed interface InlineNode
        permits InlineNode.TextRun, InlineNode.InlineImage, InlineNode.InlineBreak, InlineNode.InlineField {
    /// Object replacement character representing atomic inline objects in flattened text.
    char OBJECT_REPLACEMENT = '\uFFFC';

    /// Returns the number of UTF-16 code units this node occupies in the owning block's flattened offset space.
    int inlineLength();

    /// Dynamic field kinds resolved against page context during layout and pagination.
    @NotNullByDefault
    enum FieldKind {
        /// Current 1-based page number.
        PAGE_NUMBER,
        /// Total page count of the paginated document.
        PAGE_COUNT,
        /// Document title metadata.
        DOCUMENT_TITLE,
        /// Current formatted date.
        CURRENT_DATE
    }

    /// Styled text run.
    @NotNullByDefault
    record TextRun(String text, TextMarkStyle marks) implements InlineNode {
        /// Validates non-null components.
        public TextRun {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(marks, "marks");
        }

        @Override public int inlineLength() {
            return text.length();
        }
    }

    /// Atomic inline image embedded in text flow.
    @NotNullByDefault
    record InlineImage(ImageResourceId imageId, float width, float height, @Nullable String altText)
            implements InlineNode {
        /// Validates resource identity and positive finite dimensions.
        public InlineImage {
            Objects.requireNonNull(imageId, "imageId");
            if (!(width > 0f) || !Float.isFinite(width) || !(height > 0f) || !Float.isFinite(height)) {
                throw new IllegalArgumentException("InlineImage size must be finite and positive: " + width + "x" + height);
            }
        }

        @Override public int inlineLength() {
            return 1;
        }
    }

    /// Explicit soft line break (`Shift+Enter`), occupying one {@code '\n'} code unit in flattened text.
    @NotNullByDefault
    record InlineBreak() implements InlineNode {
        /// Singleton instance for soft line breaks.
        public static final InlineBreak INSTANCE = new InlineBreak();

        @Override public int inlineLength() {
            return 1;
        }
    }

    /// Atomic dynamic field resolved per page during pagination and header/footer rendering.
    @NotNullByDefault
    record InlineField(FieldKind kind, TextMarkStyle marks) implements InlineNode {
        /// Validates non-null field kind and style.
        public InlineField {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(marks, "marks");
        }

        @Override public int inlineLength() {
            return 1;
        }
    }

    /// Normalizes an inline list by dropping empty {@link TextRun}s and coalescing adjacent runs with equal marks.
    static @Unmodifiable List<InlineNode> normalize(List<? extends InlineNode> raw) {
        Objects.requireNonNull(raw, "raw");
        if (raw.isEmpty()) return List.of();
        var out = new ArrayList<InlineNode>(raw.size());
        for (var node : raw) {
            Objects.requireNonNull(node, "node");
            if (node instanceof TextRun run) {
                if (run.text().isEmpty()) continue;
                if (!out.isEmpty() && out.getLast() instanceof TextRun prev && prev.marks().equals(run.marks())) {
                    out.set(out.size() - 1, new TextRun(prev.text() + run.text(), prev.marks()));
                } else {
                    out.add(run);
                }
            } else {
                out.add(node);
            }
        }
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    /// Returns the total UTF-16 length of {@code inlines} in flattened offset space.
    static int totalLength(List<? extends InlineNode> inlines) {
        int total = 0;
        for (var node : inlines) {
            total += node.inlineLength();
        }
        return total;
    }

    /// Flattens {@code inlines} into plain text, replacing images and fields with {@link #OBJECT_REPLACEMENT}.
    static String plainText(List<? extends InlineNode> inlines) {
        if (inlines.isEmpty()) return "";
        var sb = new StringBuilder();
        for (var node : inlines) {
            switch (node) {
                case TextRun run -> sb.append(run.text());
                case InlineBreak _ -> sb.append('\n');
                case InlineImage _, InlineField _ -> sb.append(OBJECT_REPLACEMENT);
            }
        }
        return sb.toString();
    }

    /// Returns the {@link TextMarkStyle} active at {@code offset} inside {@code inlines}.
    /// At interior offsets after a run start, prefers the run containing {@code offset - 1} (matching typing affinity).
    static TextMarkStyle markAt(List<? extends InlineNode> inlines, int offset) {
        if (inlines.isEmpty()) return TextMarkStyle.DEFAULT;
        int total = totalLength(inlines);
        int clamped = Math.clamp(offset, 0, total);
        int target = clamped > 0 ? clamped - 1 : 0;
        int pos = 0;
        for (var node : inlines) {
            int next = pos + node.inlineLength();
            if (target < next || next == total) {
                return switch (node) {
                    case TextRun run -> run.marks();
                    case InlineField field -> field.marks();
                    case InlineImage _, InlineBreak _ -> TextMarkStyle.DEFAULT;
                };
            }
            pos = next;
        }
        return TextMarkStyle.DEFAULT;
    }

    /// Extracts a normalized slice covering UTF-16 interval {@code [start, end)} of {@code inlines}.
    static @Unmodifiable List<InlineNode> slice(List<? extends InlineNode> inlines, int start, int end) {
        int total = totalLength(inlines);
        int s = Math.clamp(start, 0, total);
        int e = Math.clamp(end, s, total);
        if (s == e) return List.of();
        var out = new ArrayList<InlineNode>();
        int pos = 0;
        for (var node : inlines) {
            int len = node.inlineLength();
            int next = pos + len;
            if (next <= s) {
                pos = next;
                continue;
            }
            if (pos >= e) break;
            if (node instanceof TextRun run) {
                int lo = Math.max(0, s - pos);
                int hi = Math.min(len, e - pos);
                if (lo < hi) {
                    out.add(new TextRun(run.text().substring(lo, hi), run.marks()));
                }
            } else {
                out.add(node);
            }
            pos = next;
        }
        return normalize(out);
    }
}
