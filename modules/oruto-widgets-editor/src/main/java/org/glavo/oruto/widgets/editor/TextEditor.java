package org.glavo.oruto.widgets.editor;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TextEditorWidget}.
@NotNullByDefault
public final class TextEditor extends AbstractWidgetSpec<TextEditor> {
    /// Initial plain text content.
    private final String initialText;
    /// Optional read-only override.
    private final @Nullable Boolean readOnly;
    /// Optional line numbers visibility override.
    private final @Nullable Boolean showLineNumbers;
    /// Optional syntax highlighter.
    private final @Nullable LineHighlighter highlighter;
    /// Optional placeholder text.
    private final @Nullable String placeholder;

    /// Full immutable constructor.
    private TextEditor(
            WidgetModifiers modifiers,
            String initialText,
            @Nullable Boolean readOnly,
            @Nullable Boolean showLineNumbers,
            @Nullable LineHighlighter highlighter,
            @Nullable String placeholder
    ) {
        super(modifiers);
        this.initialText = Objects.requireNonNull(initialText, "initialText");
        this.readOnly = readOnly;
        this.showLineNumbers = showLineNumbers;
        this.highlighter = highlighter;
        this.placeholder = placeholder;
    }

    /// Creates an empty declarative text editor.
    public static TextEditor create() {
        return of("");
    }

    /// Creates a declarative text editor seeded with {@code initialText}.
    public static TextEditor of(String initialText) {
        return new TextEditor(WidgetModifiers.EMPTY, initialText, null, null, null, null);
    }

    @Override
    protected TextEditor withModifiers(WidgetModifiers next) {
        return new TextEditor(next, initialText, readOnly, showLineNumbers, highlighter, placeholder);
    }

    /// Returns a copy toggling read-only editing.
    public TextEditor readOnly(boolean enabled) {
        return new TextEditor(modifiers, initialText, enabled, showLineNumbers, highlighter, placeholder);
    }

    /// Returns a copy toggling line numbers.
    public TextEditor showLineNumbers(boolean enabled) {
        return new TextEditor(modifiers, initialText, readOnly, enabled, highlighter, placeholder);
    }

    /// Returns a copy configuring a syntax {@link LineHighlighter}.
    public TextEditor highlighter(@Nullable LineHighlighter highlighter) {
        return new TextEditor(modifiers, initialText, readOnly, showLineNumbers, highlighter, placeholder);
    }

    /// Returns a copy configuring placeholder text.
    public TextEditor placeholder(@Nullable String placeholder) {
        return new TextEditor(modifiers, initialText, readOnly, showLineNumbers, highlighter, placeholder);
    }

    @Override
    protected Widget createWidget() {
        var editor = TextEditorWidget.of(initialText);
        if (readOnly != null) editor.readOnly(readOnly);
        if (showLineNumbers != null) editor.showLineNumbers(showLineNumbers);
        if (highlighter != null) editor.highlighter(highlighter);
        if (placeholder != null) editor.placeholder(placeholder);
        return editor;
    }
}
