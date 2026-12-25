package cloud.oruto.widgets;

import cloud.oruto.base.reactive.*;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.*;

import java.util.function.Consumer;

/// Masked input with an optional reveal button.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PasswordField extends TextField {
    private Signal<Boolean> revealable = Signal.of(true);
    private final Signal<Boolean> revealed = Signal.of(false);

    private PasswordField(String initial, @Nullable ReadableSignal<String> source, Consumer<String> change) {
        super(initial, source, change);
        input().passwordMode(true).sensitive(true);
        accessory(Switch.of(Signal.computed(() -> revealable.get()), enabled -> enabled ? Switch.of(revealed, visible ->
                button(visible ? StandardIcon.EYE_OFF : StandardIcon.EYE,
                        visible ? "Hide password" : "Show password", () -> {
                            input().passwordMode(visible);
                            revealed.set(!visible);
                        })) : Box.create()));
    }

    public PasswordField revealable(boolean enabled) {
        if (isMounted()) revealable.set(enabled); else revealable = Signal.of(enabled);
        if (!enabled) {
            input().passwordMode(true);
            if (revealed.peek()) revealed.set(false);
        }
        return this;
    }

    public static PasswordField create() { return of(""); }
    public static PasswordField of(String initial) { return new PasswordField(initial, null, ignored -> {}); }
    public static PasswordField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new PasswordField(source.peek(), source, onChange);
    }

    @Override public PasswordField placeholder(String text) { super.placeholder(text); return this; }
    @Override public PasswordField size(ControlSize value) { super.size(value); return this; }
    @Override public PasswordField readOnly(boolean enabled) { super.readOnly(enabled); return this; }
    @Override public PasswordField invalid(boolean value) { super.invalid(value); return this; }
    @Override public PasswordField invalid(ReadableSignal<Boolean> signal) { super.invalid(signal); return this; }
    @Override public PasswordField onChange(Consumer<String> change) { super.onChange(change); return this; }
    @Override public PasswordField onSubmit(Runnable action) { super.onSubmit(action); return this; }
}
