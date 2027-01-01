package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlSize;
import org.jetbrains.annotations.*;

import java.util.function.Consumer;

/// Search input that clears on Escape outside composition.
@NotNullByDefault
public final class SearchFieldWidget extends TextFieldWidget {
    private SearchFieldWidget(String initial, @Nullable ReadableSignal<String> source, Consumer<String> change) {
        super(initial, source, change);
        leadingIcon(StandardIcon.SEARCH).clearable(true).inputMode(IMEInputMode.SEARCH);
        onKey(EventPhase.CAPTURING, cx -> {
            var key = cx.event();
            if (key.action() == KeyAction.DOWN && key.physicalKey() == PhysicalKey.ESCAPE
                    && !input().hasPreedit() && input().acceptsEdits() && !text().isEmpty()) {
                input().requestText("");
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    public static SearchFieldWidget create() { return of(""); }
    public static SearchFieldWidget of(String initial) { return new SearchFieldWidget(initial, null, ignored -> {}); }
    public static SearchFieldWidget controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new SearchFieldWidget(source.peek(), source, onChange);
    }

    @Override public SearchFieldWidget placeholder(String text) { super.placeholder(text); return this; }
    @Override public SearchFieldWidget size(ControlSize value) { super.size(value); return this; }
    @Override public SearchFieldWidget readOnly(boolean enabled) { super.readOnly(enabled); return this; }
    @Override public SearchFieldWidget invalid(boolean value) { super.invalid(value); return this; }
    /// Binds the validation state without boxing.
    @Override public SearchFieldWidget invalid(ReadableBooleanSignal signal) { super.invalid(signal); return this; }
    @Override public SearchFieldWidget invalid(ReadableSignal<Boolean> signal) { super.invalid(signal); return this; }
    @Override public SearchFieldWidget onChange(Consumer<String> change) { super.onChange(change); return this; }
    @Override public SearchFieldWidget onSubmit(Runnable action) { super.onSubmit(action); return this; }
}
