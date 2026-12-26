package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.i18n.LocaleFormatter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPane;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.editor.HighlightSpan;
import org.glavo.oruto.widgets.editor.SelectionRegion;
import org.glavo.oruto.widgets.editor.TextEditor;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemePalette;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Full-height PieceTable code and notes editor with syntax highlighting, KPIs, and file drop.
@NotNullByDefault
final class EditorPage {
    /// Utility container only.
    private EditorPage() {}

    /// Host-specific document transfers shared by the File menu and editor toolbar.
    @NotNullByDefault
    interface FileActions {
        /// Opens an existing document or saves the current snapshot.
        void choose(boolean save);

        /// Returns the reactive, localized transfer status.
        String status();
    }

    /// Builds the full-height Code Editor page (mounted without an outer ScrollView).
    static Widget build(GalleryState state, FileActions files, DemoFonts fonts,
                        ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var holder = new TextEditor[1];
        var editor = new TextEditor(state.document).showLineNumbers(true).highlighter((snapshot, index) -> {
            String line = snapshot.lineText(index);
            var palette = Theme.from(holder[0].environment()).palette();
            return highlightJsonLine(line, palette);
        });
        holder[0] = editor;
        editor.monospace(fonts.editorChain(state.locale.peek(), state.editorFontFamily.peek()));

        var revText = GalleryComponents.boundText(() -> m.edRevBadge(state.documentRevision.get()),
                12f, 500, true).maxLines(1);
        var header = GalleryComponents.pageHeader(m.edTitle(), null, revText);

        var toolbar = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of(m.edOpen(), () -> files.choose(false)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.edSave(), () -> files.choose(true)).size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.edUndo(), editor::undo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                ActionButton.of(m.edRedo(), editor::redo).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                FlexItem.grow(1).applyTo(GalleryComponents.boundText(files::status, 12f, 400, true).maxLines(1)));

        var editorBox = Box.create().clipContent(true).child(editor);
        editorBox.style(s -> s.rounded(12f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(editorBox.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(editorBox.environment()).palette().borderSubtle()));

        var stats = new SelectionRegion(
                Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        statLine(m.edLines(), () -> {
                            state.documentRevision.get();
                            return LocaleFormatter.formatInteger(m.locale(), state.document.snapshot().lineCount());
                        }),
                        statLine(m.edWords(), () -> {
                            state.documentRevision.get();
                            return LocaleFormatter.formatInteger(m.locale(), countWords(state.document.snapshot().fullText()));
                        }),
                        statLine(m.edChars(), () -> {
                            state.documentRevision.get();
                            return LocaleFormatter.formatInteger(m.locale(), state.document.snapshot().length());
                        }),
                        statLine(m.edRevision(), () -> {
                            state.documentRevision.get();
                            return "#" + LocaleFormatter.formatInteger(m.locale(), state.document.snapshot().editRevision());
                        })));

        var editorSurface = new EditorFontBinder(state, fonts, editor, editorBox);

        var editorFontField = Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(
                        GalleryComponents.fieldLabel(m.edFont()),
                        FontPicker.trigger(state, FontPicker.Mode.EDITOR, state.editorFontFamily,
                                state::editorFontDisplayLabel, activeFontPicker, state.editorFontFamily::set,
                                openFontPicker));

        var inspector = GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        editorFontField,
                        GalleryComponents.divider(state.vertical()),
                        GalleryComponents.subtlePanel(stats)));

        var split = SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                new SplitPaneItem(editorSurface, state.vertical() ? 320f : 360f, Float.POSITIVE_INFINITY, 0.70f, false),
                new SplitPaneItem(inspector, 220f, Float.POSITIVE_INFINITY, 0.30f, true)));

        return Box.create().style(s -> s.paddingInline(24f).paddingBlock(18f)).child(
                Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(header, toolbar, FlexItem.grow(1).applyTo(split)));
    }

    /// Highlights one line of RFC 8259 JSON with ordered, non-overlapping spans.
    private static List<HighlightSpan> highlightJsonLine(String line, ThemePalette p) {
        int len = line.length();
        if (len == 0) return List.of();
        var spans = new ArrayList<HighlightSpan>();
        int i = 0;
        while (i < len) {
            char ch = line.charAt(i);
            if (Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            if (isJsonPunctuation(ch)) {
                spans.add(new HighlightSpan(i, i + 1, p.textSecondary(), false, false));
                i++;
                continue;
            }
            if (ch == '"') {
                i = scanJsonString(line, i, spans, p);
                continue;
            }
            if (ch == '-' || (ch >= '0' && ch <= '9')) {
                i = scanJsonNumber(line, i, spans, p);
                continue;
            }
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || ch == '_') {
                int start = i;
                i++;
                while (i < len && (Character.isLetterOrDigit(line.charAt(i)) || line.charAt(i) == '_')) i++;
                String word = line.substring(start, i);
                if ("true".equals(word) || "false".equals(word)) {
                    spans.add(new HighlightSpan(start, i, p.notice(), true, false));
                } else if ("null".equals(word)) {
                    spans.add(new HighlightSpan(start, i, p.notice(), false, true));
                } else {
                    spans.add(new HighlightSpan(start, i, p.negative(), false, false));
                }
                continue;
            }
            int start = i;
            i++;
            while (i < len) {
                char next = line.charAt(i);
                if (Character.isWhitespace(next) || next == '"' || isJsonPunctuation(next)) break;
                i++;
            }
            spans.add(new HighlightSpan(start, i, p.negative(), false, false));
        }
        return spans;
    }

    /// Scans a double-quoted JSON key or string literal and highlights valid or invalid escape sequences.
    private static int scanJsonString(String line, int start, List<HighlightSpan> spans, ThemePalette p) {
        int len = line.length();
        int close = -1;
        for (int j = start + 1; j < len; j++) {
            char c = line.charAt(j);
            if (c == '\\') {
                j++;
            } else if (c == '"') {
                close = j;
                break;
            }
        }
        if (close < 0) {
            spans.add(new HighlightSpan(start, len, p.negative(), false, false));
            return len;
        }
        int look = close + 1;
        while (look < len && Character.isWhitespace(line.charAt(look))) look++;
        boolean isKey = look < len && line.charAt(look) == ':';
        var baseColor = isKey ? p.accent() : p.positive();
        boolean bold = isKey;
        int end = close + 1;
        int segStart = start;
        int j = start + 1;
        while (j < close) {
            if (line.charAt(j) != '\\') {
                j++;
                continue;
            }
            if (j > segStart) {
                spans.add(new HighlightSpan(segStart, j, baseColor, bold, false));
            }
            if (j + 1 >= close) {
                spans.add(new HighlightSpan(j, close, p.negative(), true, false));
                segStart = close;
                break;
            }
            char esc = line.charAt(j + 1);
            if (esc == 'u') {
                int avail = Math.min(close, j + 6);
                boolean validHex = (avail == j + 6);
                if (validHex) {
                    for (int h = j + 2; h < j + 6; h++) {
                        if (!isHexDigit(line.charAt(h))) {
                            validHex = false;
                            break;
                        }
                    }
                }
                spans.add(new HighlightSpan(j, avail, validHex ? p.notice() : p.negative(), true, false));
                j = avail;
                segStart = avail;
            } else if (isSimpleJsonEscape(esc)) {
                spans.add(new HighlightSpan(j, j + 2, p.notice(), true, false));
                j += 2;
                segStart = j;
            } else {
                spans.add(new HighlightSpan(j, j + 2, p.negative(), true, false));
                j += 2;
                segStart = j;
            }
        }
        if (segStart < end) {
            spans.add(new HighlightSpan(segStart, end, baseColor, bold, false));
        }
        return end;
    }

    /// Scans an RFC 8259 numeric literal and flags malformed tokens in negative color.
    private static int scanJsonNumber(String line, int start, List<HighlightSpan> spans, ThemePalette p) {
        int len = line.length();
        int j = start;
        boolean valid = true;
        if (line.charAt(j) == '-') j++;
        if (j >= len || !isAsciiDigit(line.charAt(j))) {
            valid = false;
        } else if (line.charAt(j) == '0') {
            j++;
        } else {
            j++;
            while (j < len && isAsciiDigit(line.charAt(j))) j++;
        }
        if (valid && j < len && line.charAt(j) == '.') {
            j++;
            if (j >= len || !isAsciiDigit(line.charAt(j))) {
                valid = false;
            } else {
                while (j < len && isAsciiDigit(line.charAt(j))) j++;
            }
        }
        if (valid && j < len && (line.charAt(j) == 'e' || line.charAt(j) == 'E')) {
            j++;
            if (j < len && (line.charAt(j) == '+' || line.charAt(j) == '-')) j++;
            if (j >= len || !isAsciiDigit(line.charAt(j))) {
                valid = false;
            } else {
                while (j < len && isAsciiDigit(line.charAt(j))) j++;
            }
        }
        if (valid && j < len && isNumberTrailer(line.charAt(j))) {
            valid = false;
        }
        if (!valid) {
            while (j < len) {
                char c = line.charAt(j);
                if (Character.isWhitespace(c) || c == '"' || isJsonPunctuation(c)) break;
                j++;
            }
            spans.add(new HighlightSpan(start, j, p.negative(), false, false));
            return j;
        }
        spans.add(new HighlightSpan(start, j, p.informative(), false, false));
        return j;
    }

    /// Returns whether a character is RFC 8259 structural punctuation.
    private static boolean isJsonPunctuation(char ch) {
        return ch == '{' || ch == '}' || ch == '[' || ch == ']' || ch == ':' || ch == ',';
    }

    /// Returns whether a character following '\\\\' is a valid single-char JSON escape.
    private static boolean isSimpleJsonEscape(char ch) {
        return ch == '"' || ch == '\\' || ch == '/' || ch == 'b' || ch == 'f' || ch == 'n' || ch == 'r' || ch == 't';
    }

    /// Returns whether a character is an ASCII hexadecimal digit.
    private static boolean isHexDigit(char ch) {
        return (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F');
    }

    /// Returns whether a character is an ASCII decimal digit.
    private static boolean isAsciiDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    /// Returns whether a character invalidates the boundary immediately after a JSON number.
    private static boolean isNumberTrailer(char ch) {
        return isAsciiDigit(ch) || (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || ch == '_' || ch == '.';
    }

    /// Builds one compact selectable key-value metric line for the editor inspector.
    private static Widget statLine(String label, java.util.function.Supplier<String> value) {
        return Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(GalleryComponents.text(label, 12f, 500, true).maxLines(1)),
                GalleryComponents.boundText(value, 13f, 600, false).maxLines(1));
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

        /// Defers monospace chain updates until after commit whenever locale, font selection, or catalog changes.
        @Override
        protected Widget build(BuildContext cx) {
            var appliedLocale = new Locale[]{state.locale.peek()};
            var appliedFamily = new String[]{state.editorFontFamily.peek()};
            var appliedCatalog = new int[]{state.fontCatalogRevision.peek()};
            cx.scope().effect(() -> {
                var locale = state.locale.get();
                var family = state.editorFontFamily.get();
                int catalog = state.fontCatalogRevision.get();
                if (locale.equals(appliedLocale[0]) && family.equals(appliedFamily[0]) && catalog == appliedCatalog[0]) {
                    return;
                }
                appliedLocale[0] = locale;
                appliedFamily[0] = family;
                appliedCatalog[0] = catalog;
                var chain = fonts.editorChain(locale, family);
                cx.runtime().scheduleAfterCommit(() -> {
                    if (!editor.isMounted()) return;
                    editor.monospace(chain);
                });
            });
            return child;
        }
    }
}
