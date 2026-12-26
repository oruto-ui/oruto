package org.glavo.oruto.core.focus;

import org.jetbrains.annotations.*;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.Widget;
import java.util.Objects;
import java.util.function.Function;

/// Retains a viewport's logical item across slot recycling, never a retired widget.
@NotNullByDefault
@SuppressWarnings("exports")
public final class FocusKey {
    /// Owner receives temporary focus while the item is absent.
    private final Widget owner;
    /// Business key requested or most recently entered.
    private @Nullable Object key;
    /// Source used for re-entry.
    private FocusOrigin origin = FocusOrigin.PROGRAMMATIC;
    /// A requested neighbor may replace a still-mounted item.
    private boolean pending;

    /// Resolves direct child slots while their keys are still known.
    public FocusKey(Widget owner, Function<Widget, @Nullable Object> identify) {
        this.owner = owner;
        owner.onFocusIn(event -> {
            Widget w = event.target().widget();
            if (w == owner) return;
            while (w.parent() != owner) {
                if (w.parent() == null) return;
                w = w.parent();
            }
            key = identify.apply(w);
            origin = event.origin();
            pending = false;
        });
        owner.onFocusOut(event -> {
            if (event.relatedTarget() == null || event.relatedTarget().widget() != owner) {
                key = null;
                pending = false;
            }
        });
    }

    /// Current business key, including an offscreen destination.
    public @Nullable Object value() { return key; }

    /// Enters a mounted neighbor or waits for the next realization.
    public boolean move(Object destination, @Nullable Widget slot, FocusOrigin cause) {
        if (slot != null) return owner.focusManager().focusInitial(slot, cause);
        key = destination;
        pending = true;
        origin = cause;
        return true;
    }

    /// Restores only if neither the slot nor the focused viewport changed meanwhile.
    public void realized(UiRuntime runtime, @Nullable Widget slot) {
        if (key == null || slot == null) return;
        var focus = runtime.focusManager().currentFocus();
        if (!pending && (focus == null || focus.widget() != owner)) return;
        var guard = slot.mountGuard();
        Object expected = key;
        runtime.scheduleAfterCommit(() -> {
            if (!guard.isAlive() || !Objects.equals(expected, key)) return;
            var manager = runtime.focusManager();
            var current = manager.currentFocus();
            if (current == null || !pending && current.widget() != owner) return;
            pending = false;
            manager.focusInitial(slot, origin);
        });
    }
}
