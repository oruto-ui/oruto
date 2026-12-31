package org.glavo.oruto.widgets.editor;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TextAreaWidget}.
@NotNullByDefault
public final class TextArea extends AbstractWidgetSpec<TextArea> {
    /// Initial text when uncontrolled.
    private final String initialText;
    /// Optional authoritative signal when controlled.
    private final @Nullable ReadableSignal<String> source;
    /// Change callback when controlled or observing uncontrolled edits.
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
    /// Optional UTF-16 length limit.
    private final @Nullable Integer maxLength;
    /// Optional reactive invalid state signal.
    private final @Nullable ReadableBooleanSignal invalid;
    /// Optional control density size.
    private final @Nullable ControlSize size;
    /// Optional submit-on-Enter toggle.
    private final @Nullable Boolean submitOnEnter;
    /// Optional submit callback.
    private final @Nullable Runnable onSubmit;
    /// Optional keymap preset override.
    private final @Nullable KeymapPreset keymapPreset;
    /// Optional highest-priority per-control input map override.
    private final @Nullable InputMap<TextEditorWidget> inputMapOverride;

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
            @Nullable Boolean showCharacterCount,
            @Nullable Integer maxLength,
            @Nullable ReadableBooleanSignal invalid,
            @Nullable ControlSize size,
            @Nullable Boolean submitOnEnter,
            @Nullable Runnable onSubmit,
            @Nullable KeymapPreset keymapPreset,
            @Nullable InputMap<TextEditorWidget> inputMapOverride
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
        this.maxLength = maxLength;
        this.invalid = invalid;
        this.size = size;
        this.submitOnEnter = submitOnEnter;
        this.onSubmit = onSubmit;
        this.keymapPreset = keymapPreset;
        this.inputMapOverride = inputMapOverride;
    }

    /// Creates an empty uncontrolled declarative text area.
    public static TextArea create() {
        return of("");
    }

    /// Creates an uncontrolled declarative text area seeded with {@code initialText}.
    public static TextArea of(String initialText) {
        return new TextArea(WidgetModifiers.EMPTY, initialText, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled declarative text area synchronized with {@code source}.
    public static TextArea controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(onChange, "onChange");
        return new TextArea(WidgetModifiers.EMPTY, "", source, onChange, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected TextArea withModifiers(WidgetModifiers next) {
        return new TextArea(next, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, submitOnEnter, onSubmit,
                keymapPreset, inputMapOverride);
    }

    /// Returns a copy setting placeholder text.
    public TextArea placeholder(@Nullable String placeholder) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, submitOnEnter, onSubmit,
                keymapPreset, inputMapOverride);
    }

    /// Returns a copy toggling read-only editing.
    public TextArea readOnly(boolean enabled) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, enabled,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, submitOnEnter, onSubmit,
                keymapPreset, inputMapOverride);
    }

    /// Returns a copy setting a fixed visible row count.
    public TextArea rows(int count) {
        return autoResize(count, count);
    }

    /// Returns a copy configuring automatic row resizing bounds.
    public TextArea autoResize(int minRows, int maxRows) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, submitOnEnter, onSubmit,
                keymapPreset, inputMapOverride);
    }

    /// Returns a copy toggling the character counter footer.
    public TextArea showCharacterCount(boolean enabled) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, enabled, maxLength, invalid, size, submitOnEnter, onSubmit,
                keymapPreset, inputMapOverride);
    }

    /// Returns a copy setting the maximum UTF-16 character length.
    public TextArea maxLength(int limit) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, limit, invalid, size, submitOnEnter, onSubmit,
                keymapPreset, inputMapOverride);
    }

    /// Returns a copy setting static invalid validation state.
    public TextArea invalid(boolean value) {
        return invalid(Signal.ofBoolean(value));
    }

    /// Returns a copy binding reactive invalid validation state.
    public TextArea invalid(ReadableBooleanSignal signal) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, Objects.requireNonNull(signal, "signal"),
                size, submitOnEnter, onSubmit, keymapPreset, inputMapOverride);
    }

    /// Returns a copy setting control density size.
    public TextArea size(ControlSize size) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid,
                Objects.requireNonNull(size, "size"), submitOnEnter, onSubmit, keymapPreset, inputMapOverride);
    }

    /// Returns a copy controlling whether unmodified Enter submits the field.
    public TextArea submitOnEnter(boolean enabled) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, enabled, onSubmit,
                keymapPreset, inputMapOverride);
    }

    /// Returns a copy registering the submit action.
    public TextArea onSubmit(Runnable action) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, submitOnEnter,
                Objects.requireNonNull(action, "action"), keymapPreset, inputMapOverride);
    }

    /// Returns a copy registering a committed edit listener.
    public TextArea onChange(Consumer<String> listener) {
        return new TextArea(modifiers, initialText, source, Objects.requireNonNull(listener, "listener"),
                placeholder, readOnly, minRows, maxRows, showCharacterCount, maxLength, invalid,
                size, submitOnEnter, onSubmit, keymapPreset, inputMapOverride);
    }

    /// Returns a copy overriding the active {@link KeymapPreset} on the inner editor.
    public TextArea keymapPreset(@Nullable KeymapPreset preset) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, submitOnEnter, onSubmit,
                preset, inputMapOverride);
    }

    /// Returns a copy installing a highest-priority {@link InputMap} override on the inner editor.
    public TextArea inputMapOverride(@Nullable InputMap<TextEditorWidget> override) {
        return new TextArea(modifiers, initialText, source, onChange, placeholder, readOnly,
                minRows, maxRows, showCharacterCount, maxLength, invalid, size, submitOnEnter, onSubmit,
                keymapPreset, override);
    }

    @Override
    protected Widget createWidget() {
        TextAreaWidget area;
        if (source != null) {
            area = TextAreaWidget.controlled(source, Objects.requireNonNull(onChange));
        } else {
            area = TextAreaWidget.of(initialText);
            if (onChange != null) area.onChange(onChange);
        }
        if (placeholder != null) area.placeholder(placeholder);
        if (readOnly != null) area.readOnly(readOnly);
        if (minRows != null && maxRows != null) area.autoResize(minRows, maxRows);
        if (showCharacterCount != null) area.showCharacterCount(showCharacterCount);
        if (maxLength != null) area.maxLength(maxLength);
        if (invalid != null) area.invalid(invalid);
        if (size != null) area.size(size);
        if (submitOnEnter != null) area.submitOnEnter(submitOnEnter);
        if (onSubmit != null) area.onSubmit(onSubmit);
        if (keymapPreset != null) area.editor().keymapPreset(keymapPreset);
        if (inputMapOverride != null) area.editor().inputMapOverride(inputMapOverride);
        return area;
    }
}
