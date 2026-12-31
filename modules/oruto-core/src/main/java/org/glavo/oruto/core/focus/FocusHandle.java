package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/// Imperative focus and reactive state for a single widget or pane.
@NotNullByDefault
public final class FocusHandle {
    /// Direct focus, including a focused control part.
    private final BooleanSignal focused = Signal.ofBoolean(false);
    /// Inclusive subtree focus.
    private final BooleanSignal within = Signal.ofBoolean(false);
    /// Direct focus with a visible ring.
    private final BooleanSignal visible = Signal.ofBoolean(false);
    /// Bindings resolved from the focused leaf outward.
    private final Map<KeyboardAccelerator, Runnable> shortcuts = new LinkedHashMap<>();
    /// The current attachment.
    private @Nullable Widget owner;

    /// Creates a detached handle.
    public FocusHandle() {}

    /// Creates a detached handle.
    public static FocusHandle create() { return new FocusHandle(); }

    /// Tracks direct focus.
    public ReadableBooleanSignal isFocused() { return focused; }

    /// Tracks inclusive subtree focus.
    public ReadableBooleanSignal isFocusWithin() { return within; }

    /// Tracks direct ring visibility.
    public ReadableBooleanSignal isFocusVisible() { return visible; }

    /// Returns the current attachment.
    public @Nullable Widget owner() { return owner; }

    /// Synchronizes the widget's sparse association.
    public void bind(@Nullable Widget widget) {
        if (widget != null && widget.focusHandle() != this) throw new IllegalArgumentException("Missing attachment");
        var previous = owner;
        owner = widget;
        if (widget != null && widget.isMounted()) widget.focusManager().sync(widget);
        else if (previous != null && previous.isMounted()) previous.focusManager().resetHandle(this);
        else update(false, false, false);
    }

    /// Publishes one coherent state.
    void update(boolean direct, boolean inside, boolean ring) {
        if (focused.peek() == direct && within.peek() == inside && visible.peek() == ring) return;
        Signal.batch(() -> {
            focused.set(direct);
            within.set(inside);
            visible.set(ring);
        });
    }

    /// Requests programmatic focus.
    public boolean focus() { return focus(FocusOrigin.PROGRAMMATIC); }

    /// Enters a pane through its initial target.
    public boolean focus(FocusOrigin origin) {
        if (owner == null || !owner.isMounted()) return false;
        var manager = owner.focusManager();
        return owner.isFocusable() && !owner.focusScope().rememberLastFocus()
                ? manager.requestFocus(new FocusTarget(owner), origin) : manager.focusInitial(owner, origin);
    }

    /// Clears focus only within this attachment.
    public void blur() {
        if (owner != null && owner.isMounted() && within.peek()) owner.focusManager().clearFocus();
    }

    /// Replaces the local action for a keyboard accelerator.
    public FocusHandle onShortcut(KeyboardAccelerator accelerator, Runnable action) {
        shortcuts.put(Objects.requireNonNull(accelerator), Objects.requireNonNull(action));
        return this;
    }

    /// Reports whether any registered local shortcut matches {@code event}.
    public boolean matchesShortcut(KeyEvent event, int primaryModifierMask) {
        for (var accelerator : shortcuts.keySet()) {
            if (accelerator.matches(event, primaryModifierMask)) return true;
        }
        return false;
    }

    /// Executes a matching local action using {@code primaryModifierMask}.
    public boolean runShortcut(KeyEvent event, int primaryModifierMask) {
        for (var entry : shortcuts.entrySet()) {
            if (entry.getKey().matches(event, primaryModifierMask)) {
                entry.getValue().run();
                return true;
            }
        }
        return false;
    }
}
