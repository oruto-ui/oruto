package cloud.oruto.demo;

import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.i18n.LocaleFormatter;
import cloud.oruto.text.WritingMode;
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
        var m = state.messages();
        var holder = new TextEditor[1];
        var editor = new TextEditor(state.notes).showLineNumbers(true).highlighter((snapshot, index) -> {
            String line = snapshot.lineText(index);
            var palette = Theme.from(holder[0].environment()).palette();
            return highlightLine(line, palette);
        });
        holder[0] = editor;

        var toolbar = Row.create().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of(m.pgOpen(), () -> files.choose(false)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.pgSave(), () -> files.choose(true)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.pgUndo(), editor::undo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of(m.pgRedo(), editor::redo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of(m.pgCue(), state::insertCueInNotes).size(ControlSize.S)
                        .variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL),
                FlexItem.grow(1).applyTo(TextWidget.bind(files::status).maxLines(1).style(s -> s.fontSize(12f))));

        var stats = Row.create().gap(10).children(
                StudioComponents.metricTile(m.pgLines(), () -> {
                    state.notesRevision.get();
                    return LocaleFormatter.formatInteger(m.locale(), state.notes.snapshot().lineCount());
                }, StudioComponents.BadgeTone.NEUTRAL),
                StudioComponents.metricTile(m.pgWords(), () -> {
                    state.notesRevision.get();
                    return LocaleFormatter.formatInteger(m.locale(), countWords(state.notes.snapshot().fullText()));
                }, StudioComponents.BadgeTone.INFORMATIVE),
                StudioComponents.metricTile(m.pgCharacters(), () -> {
                    state.notesRevision.get();
                    return LocaleFormatter.formatInteger(m.locale(), state.notes.snapshot().length());
                }, StudioComponents.BadgeTone.NEUTRAL),
                StudioComponents.metricTile(m.pgRevision(), () -> {
                    state.notesRevision.get();
                    return "#" + LocaleFormatter.formatInteger(m.locale(), state.notes.snapshot().editRevision());
                }, StudioComponents.BadgeTone.ACCENT));

        var reference = new SelectionRegion(Column.create().gap(5).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                TextWidget.bind(() -> m.pgClip(state.title.get().isBlank() ? m.pgUntitled() : state.title.get())),
                TextWidget.bind(() -> m.pgSettings(state.rangeLabel(), state.format.get(),
                        StudioWorkspacePage.qualityLabel(state.quality.get(), m))),
                TextWidget.of(m.pgSelectHint())
                        .style(s -> s.fontSize(12f))));

        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        StudioComponents.sectionHeader(m.pgNotes(),
                                m.pgNotesDetail(),
                                StudioComponents.badge(() -> m.pgRevisionLabel(state.notesRevision.get()),
                                        StudioComponents.BadgeTone.NEUTRAL)),
                        toolbar,
                        Box.create().height(264).child(new EnvironmentProvider(
                                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), editor)))),
                stats,
                StudioComponents.card(Column.create().gap(8).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        StudioComponents.sectionHeader(m.pgSummary(),
                                m.pgSummaryDetail(), null),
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
