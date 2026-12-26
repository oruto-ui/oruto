package org.glavo.oruto.widgets.editor;

import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Persistent AVL sequence. Each append chunk owns one shared index of LF offsets.
@NotNullByDefault
sealed interface Piece {
    /// Number of UTF-16 units below this node.
    int length();

    /// Number of line breaks below this node.
    int breaks();

    /// Height including the current node.
    int height();

    /// Reads a code unit at a checked relative index.
    char at(int index);

    /// Offset of the specified LF.
    int newline(int ordinal);

    /// Counts line breaks strictly before the specified offset.
    int rank(int offset);

    /// Retains a half-open range without copying the backing characters.
    Piece slice(int start, int end);

    /// Appends a checked range in document order.
    void append(StringBuilder out, int start, int end);

    /// Builds a new immutable chunk for the original buffer or one addition.
    static Piece of(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') count++;
        int[] index = new int[count];
        for (int i = 0, j = 0; i < text.length(); i++) if (text.charAt(i) == '\n') index[j++] = i;
        return new Leaf(text, index, 0, text.length(), 0, count);
    }

    /// Shared view into a single indexed buffer.
    @NotNullByDefault
    record Leaf(String text, int @Unmodifiable [] index, int start, int length, int first, int breaks) implements Piece {
        /// A leaf has no subtrees.
        public int height() { return 1; }

        /// Translates to the original buffer.
        public char at(int i) { return text.charAt(start + i); }

        /// Translates from the original buffer.
        public int newline(int i) { return index[first + i] - start; }

        /// Locates the first LF at or beyond this offset.
        public int rank(int offset) {
            int i = Arrays.binarySearch(index, first, first + breaks, start + offset);
            return (i < 0 ? ~i : i) - first;
        }

        /// Shares both the text and line index across cuts.
        public Piece slice(int from, int to) {
            if (from == 0 && to == length) return this;
            int skip = rank(from);
            return new Leaf(text, index, start + from, to - from, first + skip, rank(to) - skip);
        }

        /// Copies only requested characters.
        public void append(StringBuilder out, int from, int to) {
            out.append(text, start + from, start + to);
        }
    }

    /// Cached subtree totals permit logarithmic navigation even after many edits.
    @NotNullByDefault
    record Branch(Piece left, Piece right, int length, int breaks, int height) implements Piece {
        /// Both children must be nonempty.
        Branch(Piece a, Piece b) {
            this(a, b, Math.addExact(a.length(), b.length()), a.breaks() + b.breaks(),
                    1 + Math.max(a.height(), b.height()));
        }

        /// Locates the containing piece.
        public char at(int i) {
            return i < left.length() ? left.at(i) : right.at(i - left.length());
        }

        /// Locates an LF by subtree counts.
        public int newline(int i) {
            return i < left.breaks() ? left.newline(i) : left.length() + right.newline(i - left.breaks());
        }

        /// Skips complete left subtrees.
        public int rank(int offset) {
            return offset <= left.length() ? left.rank(offset) : left.breaks() + right.rank(offset - left.length());
        }

        /// Reuses all subtrees away from the two cut paths.
        public Piece slice(int start, int end) {
            if (start == 0 && end == length) return this;
            int split = left.length();
            if (end <= split) return left.slice(start, end);
            if (start >= split) return right.slice(start - split, end - split);
            return join(left.slice(start, split), right.slice(0, end - split));
        }

        /// Visits only intersecting chunks.
        public void append(StringBuilder out, int start, int end) {
            int split = left.length();
            if (start < split) left.append(out, start, Math.min(end, split));
            if (end > split) right.append(out, Math.max(0, start - split), end - split);
        }
    }

    /// Descends the taller spine until the two heights are compatible.
    static Piece join(Piece a, Piece b) {
        if (a.length() == 0) return b;
        if (b.length() == 0) return a;
        if (a.height() > b.height() + 1 && a instanceof Branch l) {
            return balance(l.left, join(l.right, b));
        }
        if (b.height() > a.height() + 1 && b instanceof Branch r) {
            return balance(join(a, r.left), r.right);
        }
        return new Branch(a, b);
    }

    /// Applies a single or double rotation after a spine grew by one level.
    private static Piece balance(Piece a, Piece b) {
        if (a.height() > b.height() + 1 && a instanceof Branch l) {
            if (l.right.height() > l.left.height() && l.right instanceof Branch m) {
                return new Branch(new Branch(l.left, m.left), new Branch(m.right, b));
            }
            return new Branch(l.left, new Branch(l.right, b));
        }
        if (b.height() > a.height() + 1 && b instanceof Branch r) {
            if (r.left.height() > r.right.height() && r.left instanceof Branch m) {
                return new Branch(new Branch(a, m.left), new Branch(m.right, r.right));
            }
            return new Branch(new Branch(a, r.left), r.right);
        }
        return new Branch(a, b);
    }
}
