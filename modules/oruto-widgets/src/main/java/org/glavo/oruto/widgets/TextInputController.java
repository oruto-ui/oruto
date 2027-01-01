package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal imperative controller for a single mounted {@link TextInput} / {@link TextFieldWidget}.
@NotNullByDefault
public final class TextInputController {
    /// Authoritative draft text value.
    private final Signal<String> text;
    /// Guards against re-entrant updates from controlled change callbacks.
    private boolean updating;
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<TextInput> attachment = new ControllerAttachment<>("TextInputController");

    /// Creates a controller starting with empty text.
    public TextInputController() {
        this("");
    }

    /// Creates a controller starting with {@code initialText}.
    public TextInputController(String initialText) {
        this.text = Signal.of(Objects.requireNonNull(initialText, "initialText"));
    }

    /// Attaches the field on mount and releases only the corresponding mount generation.
    void attach(TextFieldWidget field) {
        field.attachMountEffect(scope -> {
            var mountId = attach(field, field.input());
            scope.onDispose(() -> detach(field, mountId));
        });
    }

    /// Attaches a mounted text input owner and returns its mount generation.
    public MountId attach(Widget owner, TextInput input) {
        attachment.attach(Objects.requireNonNull(owner, "owner"), Objects.requireNonNull(input, "input"));
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Reads the current text value without subscribing.
    public String text() {
        return text.peek();
    }

    /// Returns the authoritative reactive text signal.
    public ReadableSignal<String> textSignal() {
        return text;
    }

    /// Accepts a change from the editor without requesting the same edit again.
    void acceptEdit(String value) {
        attachment.checkThread();
        text.set(value);
    }

    /// Updates the text value (requesting input update when attached).
    public void setText(String value) {
        attachment.checkThread();
        Objects.requireNonNull(value, "value");
        if (updating) return;
        updating = true;
        try {
            if (!text.peek().equals(value)) text.set(value);
            @Nullable TextInput input = attachment.target();
            if (input != null && !input.text().equals(value)) {
                input.requestText(value);
            }
        } finally {
            updating = false;
        }
    }

    /// Clears the text field.
    public void clear() {
        setText("");
    }

    /// Selects all text inside the attached editor, if mounted.
    public void selectAll() {
        attachment.checkThread();
        @Nullable TextInput input = attachment.target();
        if (input != null && input.isMounted()) {
            input.select(0, input.text().length());
        }
    }

    /// Moves keyboard focus to the attached editor, if mounted.
    public void requestFocus() {
        attachment.checkThread();
        @Nullable TextInput input = attachment.target();
        if (input != null && input.isMounted()) {
            input.focusManager().requestFocus(new FocusTarget(input, null), FocusOrigin.PROGRAMMATIC, false);
        }
    }

    /// Reports whether a live editor is attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
