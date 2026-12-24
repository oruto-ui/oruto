package cloud.oruto.demo;

import cloud.oruto.core.component.Widget;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.editor.HighlightSpan;
import cloud.oruto.widgets.editor.SelectionRegion;
import cloud.oruto.widgets.editor.TextEditor;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// Cue-sheet editor featuring a piece-table document, multi-token syntax highlighting, and selectable summary.
@NotNullByDefault
final class NotesEditorPage {
    /// Utility container only.
    private NotesEditorPage() {}

    /// Builds the Notes & Code page wired to file transfer handlers and live clip state.
    static Widget build(StudioState state, NoteFiles files) {
        var holder = new TextEditor[1];
        var editor = new TextEditor(state.notes).showLineNumbers(true).highlighter((snapshot, index) -> {
            String line = snapshot.lineText(index);
            var palette = Theme.from(holder[0].environment()).palette();
            return highlightLine(line, palette);
        });
        holder[0] = editor;

        var toolbar = Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of("Open...", () -> files.choose(false)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Save...", () -> files.choose(true)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of("Undo", editor::undo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of("Redo", editor::redo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of("Insert Cue", state::insertCueInNotes).size(ControlSize.S)
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                FlexItem.grow(1).applyTo(TextWidget.bind(files::status).maxLines(1).style(s -> s.fontSize(12f))));

        var stats = Row.create().gap(10).children(
                StudioComponents.metricTile("Lines", () -> {
                    state.notesRevision.get();
                    return String.valueOf(state.notes.snapshot().lineCount());
                }, StudioComponents.BadgeTone.NEUTRAL),
                StudioComponents.metricTile("Words", () -> {
                    state.notesRevision.get();
                    return String.valueOf(countWords(state.notes.snapshot().fullText()));
                }, StudioComponents.BadgeTone.INFORMATIVE),
                StudioComponents.metricTile("Characters", () -> {
                    state.notesRevision.get();
                    return String.valueOf(state.notes.snapshot().length());
                }, StudioComponents.BadgeTone.NEUTRAL),
                StudioComponents.metricTile("Revision", () -> {
                    state.notesRevision.get();
                    return "#" + state.notes.snapshot().editRevision();
                }, StudioComponents.BadgeTone.ACCENT));

        var reference = new SelectionRegion(Column.create().gap(5).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                TextWidget.bind(() -> "Clip: " + (state.title.get().isBlank() ? "Untitled" : state.title.get())),
                TextWidget.bind(() -> "Interval: " + state.rangeLabel()
                        + "    Format: " + state.format.get()
                        + "    Quality: " + state.quality.get()),
                TextWidget.of("Drag across these lines to select and copy formatted session metadata.")
                        .style(s -> s.fontSize(12f))));

        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        StudioComponents.sectionHeader("Notes & Cue Sheet",
                                "Piece-table editor with syntax highlighting for headings, MM:SS cues, [TAGS], comments, and quotes",
                                StudioComponents.badge(() -> "Rev #" + state.notesRevision.get(), StudioComponents.BadgeTone.NEUTRAL)),
                        toolbar,
                        Box.create().height(264).child(editor))),
                stats,
                StudioComponents.card(Column.create().gap(8).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        StudioComponents.sectionHeader("Selectable Session Summary",
                                "Native multi-line SelectionRegion mirroring the active Clip Studio state", null),
                        StudioComponents.subtleCard(reference))));
    }

    /// Highlights headings, comments, blockquotes, timestamps, bracketed tags, and quoted strings.
    private static List<HighlightSpan> highlightLine(String line, cloud.oruto.widgets.theme.ThemePalette p) {
        if (line.isEmpty()) return List.of();
        if (line.startsWith("#")) {
            return List.of(new HighlightSpan(0, line.length(), p.accent(), true, false));
        }
        String trimmed = line.stripLeading();
        if (trimmed.startsWith("//") || trimmed.startsWith(">")) {
            return List.of(new HighlightSpan(0, line.length(), p.textSecondary(), false, true));
        }
        var spans = new ArrayList<HighlightSpan>();
        int i = 0;
        while (i < line.length()) {
            char ch = line.charAt(i);
            if (ch == '[') {
                int end = line.indexOf(']', i + 1);
                if (end > i) {
                    spans.add(new HighlightSpan(i, end + 1, p.positive(), true, false));
                    i = end + 1;
                    continue;
                }
            } else if (ch == '"') {
                int end = line.indexOf('"', i + 1);
                if (end > i) {
                    spans.add(new HighlightSpan(i, end + 1, p.notice(), false, false));
                    i = end + 1;
                    continue;
                }
            } else if (i + 5 <= line.length()
                    && Character.isDigit(line.charAt(i))
                    && Character.isDigit(line.charAt(i + 1))
                    && line.charAt(i + 2) == ':'
                    && Character.isDigit(line.charAt(i + 3))
                    && Character.isDigit(line.charAt(i + 4))) {
                spans.add(new HighlightSpan(i, i + 5, p.informative(), true, false));
                i += 5;
                continue;
            }
            i++;
        }
        return spans;
    }

    /// Counts whitespace-delimited words without allocating regex arrays.
    private static int countWords(String text) {
        int count = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            boolean space = Character.isWhitespace(text.charAt(i));
            if (!space && !inWord) count++;
            inWord = !space;
        }
        return count;
    }
}
