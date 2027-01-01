package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.FormatterCommitPolicy;
import org.glavo.oruto.core.control.TextFormatter;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.control.ValidationState;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal transactional controller coordinating typed value binding, draft text, validation state,
/// and canonical commit/revert semantics for a {@link TextFormatter}-backed field.
@NotNullByDefault
public final class FormattedTextController<T extends @Nullable Object> {
    /// Reusable formatter governing parsing, filtering, validation, and canonicalization.
    private final TextFormatter<T> formatter;
    /// Authoritative committed domain value.
    private final Signal<@Nullable T> value;
    /// Current editable draft text (may hold intermediate or unformatted text mid-typing).
    private final Signal<String> draftText;
    /// Three-state validation outcome for the current draft.
    private final Signal<ValidationState> validationState = Signal.of(ValidationState.ACCEPTABLE);
    /// Whether {@link #draftText} differs from the canonical representation of {@link #value}.
    private final BooleanSignal dirty = Signal.ofBoolean(false);
    /// Guards against re-entrant synchronization feedback loops.
    private boolean updating;
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<TextInput> attachment =
            new ControllerAttachment<>("FormattedTextController");

    /// Creates a controller starting with {@code initialValue}.
    public FormattedTextController(TextFormatter<T> formatter, @Nullable T initialValue) {
        this.formatter = Objects.requireNonNull(formatter, "formatter");
        this.value = Signal.of(initialValue);
        this.draftText = Signal.of(formatter.format(initialValue));
        syncDirty();
    }

    /// Creates a controller starting with {@code formatter.defaultValue()}.
    public FormattedTextController(TextFormatter<T> formatter) {
        this(formatter, Objects.requireNonNull(formatter, "formatter").defaultValue());
    }

    /// Returns the formatter bound to this controller.
    public TextFormatter<T> formatter() {
        return formatter;
    }

    /// Attaches a mounted editor owner and returns its mount generation.
    public MountId attach(Widget owner, TextInput input) {
        attachment.attach(Objects.requireNonNull(owner, "owner"), Objects.requireNonNull(input, "input"));
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Authoritative typed value signal.
    public ReadableSignal<@Nullable T> valueSignal() {
        return value;
    }

    /// Reads the current committed typed value without subscribing.
    public @Nullable T value() {
        return value.peek();
    }

    /// Reactive draft text signal bound to the inner text editor.
    public ReadableSignal<String> draftTextSignal() {
        return draftText;
    }

    /// Reactive three-state validation outcome.
    public ReadableSignal<ValidationState> validationStateSignal() {
        return validationState;
    }

    /// Zero-boxing reactive flag indicating whether the draft differs from canonical committed text.
    public ReadableBooleanSignal dirtySignal() {
        return dirty;
    }

    /// Sets a new committed domain value and updates draft text to its canonical representation.
    public void setValue(@Nullable T nextValue) {
        attachment.checkThread();
        if (updating) return;
        updating = true;
        try {
            String canonical = formatter.format(nextValue);
            Signal.batch(() -> {
                if (!Objects.equals(value.peek(), nextValue)) {
                    value.set(nextValue);
                }
                if (!draftText.peek().equals(canonical)) {
                    draftText.set(canonical);
                }
                validationState.set(ValidationState.ACCEPTABLE);
                dirty.set(false);
            });
            @Nullable TextInput input = attachment.target();
            if (input != null && !input.text().equals(canonical)) {
                input.requestText(canonical);
            }
        } finally {
            updating = false;
        }
    }

    /// Handles an interactive draft edit from the attached editor.
    public void updateDraft(String nextDraft) {
        Objects.requireNonNull(nextDraft, "nextDraft");
        attachment.checkThread();
        if (updating) return;
        updating = true;
        try {
            draftText.set(nextDraft);
            var parsed = formatter.parse(nextDraft);
            switch (parsed) {
                case TextFormatter.ParseResult.Valid<T> valid -> {
                    validationState.set(ValidationState.ACCEPTABLE);
                    if (formatter.commitPolicy() == FormatterCommitPolicy.LIVE_WHEN_VALID
                            && !Objects.equals(value.peek(), valid.value())) {
                        value.set(valid.value());
                    }
                }
                case TextFormatter.ParseResult.Intermediate<T> _ ->
                        validationState.set(ValidationState.INTERMEDIATE);
                case TextFormatter.ParseResult.Invalid<T> _ ->
                        validationState.set(ValidationState.INVALID);
            }
            syncDirty();
        } finally {
            updating = false;
        }
    }

    /// Runs optional validator fixup, parses the draft, commits valid values and canonicalizes text,
    /// or reverts invalid drafts to the last committed value.
    public void commit() {
        attachment.checkThread();
        if (updating) return;
        String current = draftText.peek();
        if (formatter.validator() != null) {
            var state = formatter.validator().validate(current);
            if (state == ValidationState.INTERMEDIATE) {
                current = formatter.validator().fixup(current);
            }
        }
        var parsed = formatter.parse(current);
        if (parsed instanceof TextFormatter.ParseResult.Valid<T> valid) {
            setValue(valid.value());
        } else {
            revert();
        }
    }

    /// Reverts the draft text back to the canonical representation of the last committed value.
    public void revert() {
        setValue(value.peek());
    }

    /// Moves keyboard focus to the attached editor, if mounted.
    public void focus() {
        requestFocus();
    }

    /// Moves keyboard focus to the attached editor, if mounted (aligned with {@code TextInputController#requestFocus()}).
    public void requestFocus() {
        attachment.checkThread();
        @Nullable TextInput input = attachment.target();
        if (input != null && input.isMounted()) {
            input.focusManager().requestFocus(new FocusTarget(input, null), FocusOrigin.PROGRAMMATIC, false);
        }
    }

    /// Selects all text inside the attached editor, if mounted.
    public void selectAll() {
        attachment.checkThread();
        @Nullable TextInput input = attachment.target();
        if (input != null && input.isMounted()) {
            input.select(0, input.text().length());
        }
    }

    /// Reports whether a live editor is attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }

    private void syncDirty() {
        String canonical = formatter.format(value.peek());
        dirty.set(!draftText.peek().equals(canonical));
    }
}
