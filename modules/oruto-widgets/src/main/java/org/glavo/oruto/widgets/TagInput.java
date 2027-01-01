package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative free-form pill tag input specification backed by {@link TagInputWidget}.
@NotNullByDefault
public final class TagInput extends AbstractWidgetSpec<TagInput> {
    /// Initial tags in uncontrolled mode.
    private final @Unmodifiable List<String> initialTags;
    /// Optional controlled tag list signal.
    private final @Nullable ReadableSignal<@Unmodifiable List<String>> tagsSignal;
    /// Change callback invoked when tags are committed or removed.
    private final @Nullable Consumer<@Unmodifiable List<String>> onChange;
    /// Placeholder text displayed when no tags exist and input is empty.
    private final @Nullable String placeholder;
    /// Characters acting as token commit delimiters.
    private final String delimiters;
    /// Whether blurring the inline editor commits pending text.
    private final boolean commitOnBlur;
    /// Whether duplicate tag values are permitted.
    private final boolean allowDuplicates;
    /// Maximum number of tags (`<= 0` means unlimited).
    private final int maxTags;
    /// Optional validator returning an error message string, or {@code null} when valid.
    private final @Nullable Function<String, @Nullable String> validator;
    /// Optional suggestion provider populating a lightweight anchored popup.
    private final @Nullable Function<String, @Unmodifiable List<String>> suggestions;
    /// Whether edits are blocked while tags remain readable.
    private final boolean readOnly;
    /// Control sizing density.
    private final ControlSize size;

    /// Constructs an immutable tag input spec.
    private TagInput(WidgetModifiers modifiers,
                     @Unmodifiable List<String> initialTags,
                     @Nullable ReadableSignal<@Unmodifiable List<String>> tagsSignal,
                     @Nullable Consumer<@Unmodifiable List<String>> onChange,
                     @Nullable String placeholder, String delimiters,
                     boolean commitOnBlur, boolean allowDuplicates, int maxTags,
                     @Nullable Function<String, @Nullable String> validator,
                     @Nullable Function<String, @Unmodifiable List<String>> suggestions,
                     boolean readOnly, ControlSize size) {
        super(modifiers);
        this.initialTags = initialTags;
        this.tagsSignal = tagsSignal;
        this.onChange = onChange;
        this.placeholder = placeholder;
        this.delimiters = Objects.requireNonNull(delimiters, "delimiters");
        this.commitOnBlur = commitOnBlur;
        this.allowDuplicates = allowDuplicates;
        this.maxTags = maxTags;
        this.validator = validator;
        this.suggestions = suggestions;
        this.readOnly = readOnly;
        this.size = Objects.requireNonNull(size, "size");
    }

    /// Creates an uncontrolled tag input initialized with {@code initialTags}.
    public static TagInput of(List<String> initialTags) {
        return new TagInput(WidgetModifiers.EMPTY, List.copyOf(Objects.requireNonNull(initialTags, "initialTags")),
                null, null, null, ",", true, false, 0, null, null, false, ControlSize.M);
    }

    /// Creates a controlled tag input bound to {@code tags} and {@code onChange}.
    public static TagInput controlled(ReadableSignal<@Unmodifiable List<String>> tags,
                                      Consumer<@Unmodifiable List<String>> onChange) {
        return new TagInput(WidgetModifiers.EMPTY, List.of(),
                Objects.requireNonNull(tags, "tags"), Objects.requireNonNull(onChange, "onChange"),
                null, ",", true, false, 0, null, null, false, ControlSize.M);
    }

    /// Sets placeholder text shown inside the inline input buffer.
    public TagInput placeholder(@Nullable String value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, value, delimiters,
                commitOnBlur, allowDuplicates, maxTags, validator, suggestions, readOnly, size);
    }

    /// Sets delimiter characters committing tokens on entry or paste (default {@code ","}).
    public TagInput delimiters(String chars) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder,
                Objects.requireNonNull(chars, "chars"), commitOnBlur, allowDuplicates, maxTags,
                validator, suggestions, readOnly, size);
    }

    /// Controls whether blurring the inline editor commits pending text (default {@code true}).
    public TagInput commitOnBlur(boolean value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder, delimiters,
                value, allowDuplicates, maxTags, validator, suggestions, readOnly, size);
    }

    /// Controls whether duplicate tags are allowed (default {@code false}).
    public TagInput allowDuplicates(boolean value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder, delimiters,
                commitOnBlur, value, maxTags, validator, suggestions, readOnly, size);
    }

    /// Limits the maximum tag count ({@code <= 0} means unlimited).
    public TagInput maxTags(int value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder, delimiters,
                commitOnBlur, allowDuplicates, value, validator, suggestions, readOnly, size);
    }

    /// Installs a validator returning {@code null} for valid tokens or an error message blocking commit.
    public TagInput validator(@Nullable Function<String, @Nullable String> value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder, delimiters,
                commitOnBlur, allowDuplicates, maxTags, value, suggestions, readOnly, size);
    }

    /// Installs an optional suggestion provider displayed in an anchored typeahead popup.
    public TagInput suggestions(@Nullable Function<String, @Unmodifiable List<String>> value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder, delimiters,
                commitOnBlur, allowDuplicates, maxTags, validator, value, readOnly, size);
    }

    /// Marks the control read-only while preserving tag visibility.
    public TagInput readOnly(boolean value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder, delimiters,
                commitOnBlur, allowDuplicates, maxTags, validator, suggestions, value, size);
    }

    /// Sets the control size tier.
    public TagInput size(ControlSize value) {
        return new TagInput(modifiers, initialTags, tagsSignal, onChange, placeholder, delimiters,
                commitOnBlur, allowDuplicates, maxTags, validator, suggestions, readOnly,
                Objects.requireNonNull(value, "value"));
    }

    /// Attaches a change listener (useful in uncontrolled mode).
    public TagInput onChange(Consumer<@Unmodifiable List<String>> listener) {
        return new TagInput(modifiers, initialTags, tagsSignal, Objects.requireNonNull(listener, "listener"),
                placeholder, delimiters, commitOnBlur, allowDuplicates, maxTags, validator, suggestions, readOnly, size);
    }

    @Override
    protected TagInput withModifiers(WidgetModifiers next) {
        return new TagInput(next, initialTags, tagsSignal, onChange, placeholder, delimiters,
                commitOnBlur, allowDuplicates, maxTags, validator, suggestions, readOnly, size);
    }

    @Override
    protected Widget createWidget() {
        var widget = tagsSignal != null
                ? TagInputWidget.controlled(tagsSignal, Objects.requireNonNull(onChange))
                : TagInputWidget.of(initialTags);
        if (tagsSignal == null && onChange != null) widget.onChange(onChange);
        return widget.placeholder(placeholder)
                .delimiters(delimiters)
                .commitOnBlur(commitOnBlur)
                .allowDuplicates(allowDuplicates)
                .maxTags(maxTags)
                .validator(validator)
                .suggestions(suggestions)
                .readOnly(readOnly)
                .size(size);
    }
}
