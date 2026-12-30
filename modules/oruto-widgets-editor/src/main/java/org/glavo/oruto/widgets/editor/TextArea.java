package org.glavo.oruto.widgets.editor;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TextAreaWidget}.
@NotNullByDefault
public final class TextArea extends AbstractWidgetSpec<TextArea> {
    /// Initial text when uncontrolled.
    private final String initialText;
    /// Optional authoritative signal when controlled.
    private final @Nullable ReadableSignal<String> source;
    /// Change callback when controlled.
    private final @Nullable Consumer<String> onChange;
    /// Optional placeholder text.
    private final @Nullable String placeholder;
    /// Optional read-only flag.
    private final @Nullable Boolean readOnly;
    /// Optional visible row count bounds.
    private final @Nullable Integer minRows;
    /// Optional visible row count upper bound.
    private final @Nullable Integer maxRows;
    /// Optional character counter toggle.
    private final @Nullable Boolean showCharacterCount;

    /// Full immutable constructor.
    private TextArea(
            WidgetModifiers modifiers,
            String initialText,
            @Nullable ReadableSignal<String> source,
            @Nullable Consumer<String> onChange,
            @Nullable String placeholder,
            @Nullable Boolean readOnly,
            @Nullable Integer minRows,
            @Nullable Integer maxRows,
            @Nullable Boolean showCharacterCount
    ) {
        super(modifiers);
        this.initialText = Objects.requireNonNull(initialText, "initialText");
        this.source = source;
        this.onChange = onChange;
        this.placeholder = placeholder;
        this.readOnly = readOnly;
        this.minRows = minRows;
        this.maxRows = maxRows;
        this.showCharacterCount = showCharacterCount;
    }

    /// Creates an uncontrolled declarative text area seeded with {@code initialText}.
    public static TextArea of(String initialText) {
        return new TextArea(WidgetModifiers.EMPTY, initialText, null, null, null, null, null, null, null);
    }

    /// Creates a controlled declarative text area synchronized with {@code source}.
    public static TextArea controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(onChange, "onChange");
        return new TextArea(WidgetModifiers.EMPTY, "", source, onChange, null, null, null, null, null);
    }

    @Override
    protected TextArea withModifiers(WidgetModifiers next) {
        return new TextArea(next, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount);
    }

    /// Returns a copy setting placeholder text.
    public TextArea placeholder(@Nullable String placeholder) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount);
    }

    /// Returns a copy toggling read-only editing.
    public TextArea readOnly(boolean enabled) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, enabled,
                minRows, maxRows, showCharacterCount);
    }

    /// Returns a copy configuring automatic row resizing bounds.
    public TextArea autoResize(int minRows, int maxRows) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount);
    }

    /// Returns a copy toggling the character counter footer.
    public TextArea showCharacterCount(boolean enabled) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, enabled);
    }

    @Override
    protected Widget createWidget() {
        var area = source != null
                ? TextAreaWidget.controlled(source, Objects.requireNonNull(onChange))
                : TextAreaWidget.of(initialText);
        if (placeholder != null) area.placeholder(placeholder);
        if (readOnly != null) area.readOnly(readOnly);
        if (minRows != null && maxRows != null) area.autoResize(minRows, maxRows);
        if (showCharacterCount != null) area.showCharacterCount(showCharacterCount);
        return area;
    }
}
