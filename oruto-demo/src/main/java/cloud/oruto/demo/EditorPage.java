package cloud.oruto.demo;

import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.i18n.LocaleFormatter;
import cloud.oruto.scene.Brush;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.SplitOrientation;
import cloud.oruto.widgets.SplitPane;
import cloud.oruto.widgets.SplitPaneItem;
import cloud.oruto.widgets.editor.HighlightSpan;
import cloud.oruto.widgets.editor.SelectionRegion;
import cloud.oruto.widgets.editor.TextEditor;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemePalette;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Full-height PieceTable code and notes editor with syntax highlighting, KPIs, and file drop.
@NotNullByDefault
final class EditorPage {
    /// Utility container only.
    private EditorPage() {}

    /// Builds the full-height Code Editor page (mounted without an outer ScrollView).
    static Widget build(GalleryState state, NoteFiles files, DemoFonts fonts,
                        ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var holder = new TextEditor[1];
        var editor = new TextEditor(state.document).showLineNumbers(true).highlighter((snapshot, index) -> {
            String line = snapshot.lineText(index);
            var palette = Theme.from(holder[0].environment()).palette();
            return highlightLine(line, palette);
        });
        holder[0] = editor;
        editor.monospace(fonts.editorChain(state.locale.peek(), state.editorFontFamily.peek()));

        var revBadge = GalleryComponents.badge(() -> m.edRevBadge(state.documentRevision.get()),
                GalleryComponents.Tone.NEUTRAL);
        var header = GalleryComponents.pageHeader(m.edEyebrow(), m.edTitle(), m.edSubtitle(), revBadge);

        var toolbar = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of(m.edOpen(), () -> files.choose(false)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.edSave(), () -> files.choose(true)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.edUndo(), editor::undo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of(m.edRedo(), editor::redo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                GalleryComponents.divider(!state.vertical()),
                ActionButton.of(m.edPresetUi(), () -> state.loadEditorPreset(0)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.edPresetI18n(), () -> state.loadEditorPreset(1)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.edPresetNotes(), () -> state.loadEditorPreset(2)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                FlexItem.grow(1).applyTo(GalleryComponents.boundText(files::status, 12f, 400, true).maxLines(1)));

        var editorBox = Box.create().clipContent(true).child(editor);
        editorBox.style(s -> s.rounded(12f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(editorBox.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(editorBox.environment()).palette().borderSubtle()));

        var kpiRow1 = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.START).children(
                GalleryComponents.kpiTile(m.edLines(), () -> {
                    state.documentRevision.get();
                    return LocaleFormatter.formatInteger(m.locale(), state.document.snapshot().lineCount());
                }, GalleryComponents.Tone.NEUTRAL),
                GalleryComponents.kpiTile(m.edWords(), () -> {
                    state.documentRevision.get();
                    return LocaleFormatter.formatInteger(m.locale(), countWords(state.document.snapshot().fullText()));
                }, GalleryComponents.Tone.INFORMATIVE));
        var kpiRow2 = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.START).children(
                GalleryComponents.kpiTile(m.edChars(), () -> {
                    state.documentRevision.get();
                    return LocaleFormatter.formatInteger(m.locale(), state.document.snapshot().length());
                }, GalleryComponents.Tone.NEUTRAL),
                GalleryComponents.kpiTile(m.edRevision(), () -> {
                    state.documentRevision.get();
                    return "#" + LocaleFormatter.formatInteger(m.locale(), state.document.snapshot().editRevision());
                }, GalleryComponents.Tone.ACCENT));

        var selectable = new SelectionRegion(
                Flex.create(FlexDirection.BLOCK).gap(5f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.boundText(() -> {
                            state.documentRevision.get();
                            return m.edLines() + ": " + LocaleFormatter.formatInteger(m.locale(),
                                    state.document.snapshot().lineCount());
                        }, 12.5f, 500, false),
                        GalleryComponents.boundText(() -> {
                            state.documentRevision.get();
                            return m.edWords() + ": " + LocaleFormatter.formatInteger(m.locale(),
                                    countWords(state.document.snapshot().fullText()));
                        }, 12.5f, 500, false),
                        TextWidget.of(m.edSelectHint()).style(s -> s.fontSize(12f)
                                .bind(StyleKey.FOREGROUND, () -> Theme.from(editorBox.environment()).palette().textSecondary()))));

        var editorSurface = new EditorFontBinder(state, fonts, editor, editorBox);

        var editorFontField = Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        GalleryComponents.fieldLabel(m.edFont()),
                        FontPicker.trigger(state, FontPicker.Mode.EDITOR, state.editorFontFamily,
                                state::editorFontDisplayLabel, activeFontPicker, state.editorFontFamily::set,
                                openFontPicker));

        var inspector = GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        kpiRow1, kpiRow2,
                        editorFontField,
                        GalleryComponents.divider(state.vertical()),
                        GalleryComponents.sectionHeader(m.edSummaryTitle(), m.edSummaryHelp(), null),
                        GalleryComponents.subtlePanel(selectable)));

        var split = SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                new SplitPaneItem(editorSurface, state.vertical() ? 320f : 360f, Float.POSITIVE_INFINITY, 0.70f, false),
                new SplitPaneItem(inspector, 220f, Float.POSITIVE_INFINITY, 0.30f, true)));

        return Box.create().style(s -> s.paddingInline(24f).paddingBlock(18f)).child(
                Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(header, toolbar, FlexItem.grow(1).applyTo(split)));
    }

    /// Highlights headings, comments, blockquotes, annotations, timestamps, bracketed tags, and strings.
    private static List<HighlightSpan> highlightLine(String line, ThemePalette p) {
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
            } else if (ch == '@') {
                int end = i + 1;
                while (end < line.length() && Character.isJavaIdentifierPart(line.charAt(end))) end++;
                if (end > i + 1) {
                    spans.add(new HighlightSpan(i, end, p.accent(), false, false));
                    i = end;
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

    /// Counts whitespace-delimited words without regex allocation.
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

    /// Keeps the code editor fallback chain synchronized with the selected editor font and locale.
    @NotNullByDefault
    private static final class EditorFontBinder extends Component {
        /// Shared gallery state.
        private final GalleryState state;
        /// Font catalog resolving editor fallback chains.
        private final DemoFonts fonts;
        /// Target code editor receiving updated monospace font stacks.
        private final TextEditor editor;
        /// Framed editor container returned as child.
        private final Widget child;

        /// Configures the reactive font binder around the editor frame.
        EditorFontBinder(GalleryState state, DemoFonts fonts, TextEditor editor, Widget child) {
            this.state = state;
            this.fonts = fonts;
            this.editor = editor;
            this.child = child;
        }

        /// Re-binds the editor monospace chain whenever locale or editorFontFamily changes.
        @Override
        protected Widget build(BuildContext cx) {
            cx.scope().effect(() -> {
                var locale = state.locale.get();
                var family = state.editorFontFamily.get();
                editor.monospace(fonts.editorChain(locale, family));
            });
            return child;
        }
    }
}
