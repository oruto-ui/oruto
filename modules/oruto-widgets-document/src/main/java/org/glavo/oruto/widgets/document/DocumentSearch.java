package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Cross-block literal and regular-expression Find & Replace engine over {@link RichDocument}.
@NotNullByDefault
public final class DocumentSearch {
    /// Options controlling text matching behavior.
    @NotNullByDefault
    public record SearchOptions(boolean caseSensitive, boolean wholeWord, boolean regex) {
        /// Default case-insensitive substring search options.
        public static final SearchOptions DEFAULT = new SearchOptions(false, false, false);
    }

    /// Utility container only.
    private DocumentSearch() {}

    /// Finds all non-overlapping matches of {@code query} across every editable leaf block in reading order.
    public static @Unmodifiable List<DocumentSelection> findAll(
            RichDocument document, String query, SearchOptions options) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(options, "options");
        if (query.isEmpty()) return List.of();
        var pattern = compilePattern(query, options);
        var matches = new ArrayList<DocumentSelection>();
        for (int[] path : document.linearEditablePaths()) {
            String text = RichDocument.blockPlainText(document.blockAt(path));
            if (text.isEmpty()) continue;
            var matcher = pattern.matcher(text);
            while (matcher.find()) {
                int start = matcher.start();
                int end = matcher.end();
                if (start == end) continue;
                if (options.wholeWord() && !isWholeWordBoundary(text, start, end)) continue;
                matches.add(DocumentSelection.range(
                        new DocumentPosition(path, start),
                        new DocumentPosition(path, end)));
            }
        }
        return matches.isEmpty() ? List.of() : List.copyOf(matches);
    }

    /// Replaces every match across the document inside a single atomic {@code UndoStack} macro.
    ///
    /// Iterates backward so earlier offsets remain exact and surrounding inline marks are preserved
    /// by inheriting the mark active at each match start.
    public static int replaceAll(
            DocumentSession session, String query, String replacement, SearchOptions options) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(replacement, "replacement");
        Objects.requireNonNull(options, "options");
        var matches = findAll(session.document().peek(), query, options);
        if (matches.isEmpty()) return 0;
        var pattern = options.regex() ? compilePattern(query, options) : null;
        try (var _ = session.undoStack().macro("Replace All")) {
            for (int i = matches.size() - 1; i >= 0; i--) {
                var match = matches.get(i);
                var doc = session.document().peek();
                String resolved = replacement;
                if (pattern != null) {
                    String matchedText = doc.extractPlainText(match);
                    var m = pattern.matcher(matchedText);
                    if (m.matches()) {
                        resolved = m.replaceFirst(replacement);
                    }
                }
                var preservedMark = doc.markAt(new DocumentPosition(
                        match.anchor().blockPath(),
                        Math.min(match.focus().inlineOffset(), doc.blockInlineLength(match.anchor().blockPath()))));
                String textToInsert = resolved;
                session.apply(tx -> {
                    tx.setSelection(match);
                    tx.deleteSelection();
                    if (!textToInsert.isEmpty()) {
                        tx.setSelection(DocumentSelection.collapsed(match.anchor()).withStoredMarks(preservedMark));
                        tx.insertText(textToInsert);
                    }
                    return tx.label("Replace").mergeId(-1);
                });
            }
        }
        return matches.size();
    }

    /// Compiles {@code query} into a Java {@link Pattern} honoring {@code options}.
    private static Pattern compilePattern(String query, SearchOptions options) {
        int flags = options.caseSensitive() ? 0 : (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        String source = options.regex() ? query : Pattern.quote(query);
        return Pattern.compile(source, flags);
    }

    /// Verifies that {@code [start, end)} sits on word boundaries relative to adjacent characters.
    private static boolean isWholeWordBoundary(String text, int start, int end) {
        if (start > 0 && DocumentTransaction.isWordChar(Character.codePointBefore(text, start))) {
            return false;
        }
        if (end < text.length() && DocumentTransaction.isWordChar(Character.codePointAt(text, end))) {
            return false;
        }
        return true;
    }
}
