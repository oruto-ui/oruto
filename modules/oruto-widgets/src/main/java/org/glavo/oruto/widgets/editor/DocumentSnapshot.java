package org.glavo.oruto.widgets.editor;

import org.glavo.oruto.text.unicode.GraphemeBreaker;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Thread-safe committed text. LF and CRLF each terminate one line.
@NotNullByDefault
@SuppressWarnings("exports")
public final class DocumentSnapshot implements CharSequence {
    /// Shared immutable piece sequence.
    final Piece root;
    /// Revision within the owning document.
    private final long revision;

    /// Publishes a new revision without copying text.
    DocumentSnapshot(Piece root, long revision) {
        this.root = root;
        this.revision = revision;
    }

    /// Monotonic identity, including undo and redo.
    public long editRevision() { return revision; }

    /// Total number of UTF-16 units.
    @Override
    public int length() { return root.length(); }

    /// Reads across piece boundaries without flattening the document.
    @Override
    public char charAt(int index) { return root.at(Objects.checkIndex(index, length())); }

    /// Returns the requested text as a string.
    @Override
    public String subSequence(int start, int end) { return substring(start, end); }

    /// Includes the last line even when it is empty.
    public int lineCount() { return root.breaks() + 1; }

    /// First offset of a zero-based line.
    public int lineStartOffset(int line) {
        Objects.checkIndex(line, lineCount());
        return line == 0 ? 0 : root.newline(line - 1) + 1;
    }

    /// End of line content before the terminator.
    public int lineEndOffset(int line) {
        Objects.checkIndex(line, lineCount());
        if (line == root.breaks()) return length();
        int end = root.newline(line);
        return end > 0 && charAt(end - 1) == '\r' ? end - 1 : end;
    }

    /// Positions inside CRLF map to the preceding line's end.
    public LineColumn offsetToLineColumn(int offset) {
        Objects.checkFromToIndex(offset, offset, length());
        int line = root.rank(offset);
        return new LineColumn(line, Math.min(offset, lineEndOffset(line)) - lineStartOffset(line));
    }

    /// Accepts insertion points through the end of line content.
    public int lineColumnToOffset(int line, int columnUtf16) {
        int start = lineStartOffset(line);
        return start + Objects.checkIndex(columnUtf16, lineEndOffset(line) - start + 1);
    }

    /// Excludes any trailing line terminator.
    public String lineText(int line) { return substring(lineStartOffset(line), lineEndOffset(line)); }

    /// Copies a half-open UTF-16 range.
    public String substring(int start, int end) {
        Objects.checkFromToIndex(start, end, length());
        var out = new StringBuilder(end - start);
        root.append(out, start, end);
        return out.toString();
    }

    /// Materializes the entire committed document.
    public String fullText() { return substring(0, length()); }

    /// Returns the committed text.
    @Override
    public String toString() { return fullText(); }

    /// Advances one extended grapheme, including clusters spanning pieces.
    public int nextGraphemeOffset(int offset) { return GraphemeBreaker.nextBoundary(this, offset); }

    /// Retreats one extended grapheme, saturating at the start.
    public int previousGraphemeOffset(int offset) { return GraphemeBreaker.previousBoundary(this, offset); }
}
