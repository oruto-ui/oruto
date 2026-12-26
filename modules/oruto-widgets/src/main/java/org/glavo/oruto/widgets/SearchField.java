package org.glavo.oruto.widgets;

import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.spi.ime.ImeInputMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.*;

import java.util.function.Consumer;

/// Search input that clears on Escape outside composition.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SearchField extends TextField {
    private SearchField(String initial, @Nullable ReadableSignal<String> source, Consumer<String> change) {
        super(initial, source, change);
        leadingIcon(StandardIcon.SEARCH).clearable(true).inputMode(ImeInputMode.SEARCH);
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

    public static SearchField create() { return of(""); }
    public static SearchField of(String initial) { return new SearchField(initial, null, ignored -> {}); }
    public static SearchField controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new SearchField(source.peek(), source, onChange);
    }

    @Override public SearchField placeholder(String text) { super.placeholder(text); return this; }
    @Override public SearchField size(ControlSize value) { super.size(value); return this; }
    @Override public SearchField readOnly(boolean enabled) { super.readOnly(enabled); return this; }
    @Override public SearchField invalid(boolean value) { super.invalid(value); return this; }
    @Override public SearchField invalid(ReadableSignal<Boolean> signal) { super.invalid(signal); return this; }
    @Override public SearchField onChange(Consumer<String> change) { super.onChange(change); return this; }
    @Override public SearchField onSubmit(Runnable action) { super.onSubmit(action); return this; }
}
