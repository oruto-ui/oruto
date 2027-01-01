package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.*;

import java.util.function.Consumer;

/// Masked input with an optional reveal button.
@NotNullByDefault
public final class PasswordFieldWidget extends TextFieldWidget {
    private final Signal<Boolean> revealable = Signal.of(true);
    private final Signal<Boolean> revealed = Signal.of(false);

    private PasswordFieldWidget(String initial, @Nullable ReadableSignal<String> source, Consumer<String> change) {
        super(initial, source, change);
        input().passwordMode(true).sensitive(true);
        accessory(SwitchWidget.of(Signal.computed(() -> revealable.get()), enabled -> enabled ? SwitchWidget.of(revealed, visible ->
                button(visible ? StandardIcon.EYE_OFF : StandardIcon.EYE,
                        visible ? "Hide password" : "Show password", () -> {
                            input().passwordMode(visible);
                            revealed.set(!visible);
                        })) : BoxWidget.create()));
    }

    /// Enables or disables the password reveal toggle button.
    public PasswordFieldWidget revealable(boolean enabled) {
        checkMutation();
        revealable.set(enabled);
        if (!enabled) {
            input().passwordMode(true);
            if (revealed.peek()) revealed.set(false);
        }
        return this;
    }

    public static PasswordFieldWidget create() { return of(""); }
    public static PasswordFieldWidget of(String initial) { return new PasswordFieldWidget(initial, null, ignored -> {}); }
    public static PasswordFieldWidget controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new PasswordFieldWidget(source.peek(), source, onChange);
    }

    @Override public PasswordFieldWidget placeholder(String text) { super.placeholder(text); return this; }
    @Override public PasswordFieldWidget size(ControlSize value) { super.size(value); return this; }
    @Override public PasswordFieldWidget readOnly(boolean enabled) { super.readOnly(enabled); return this; }
    @Override public PasswordFieldWidget invalid(boolean value) { super.invalid(value); return this; }
    /// Binds the validation state without boxing.
    @Override public PasswordFieldWidget invalid(ReadableBooleanSignal signal) { super.invalid(signal); return this; }
    @Override public PasswordFieldWidget invalid(ReadableSignal<Boolean> signal) { super.invalid(signal); return this; }
    @Override public PasswordFieldWidget onChange(Consumer<String> change) { super.onChange(change); return this; }
    @Override public PasswordFieldWidget onSubmit(Runnable action) { super.onSubmit(action); return this; }
}
