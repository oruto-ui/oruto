package org.glavo.oruto.core.input;

import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.focus.FocusTarget;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Writer-confined shortcut sequence. Only initial presses advance the match.
@SuppressWarnings("exports")
@NotNullByDefault
public final class KeyChordMatcher {
    /// Maximum gap between successive presses.
    private final long timeoutNanos;
    /// Ordered chord.
    private final @Unmodifiable List<KeyStroke> strokes;
    /// Next expected press.
    private int index;
    /// Timestamp of the last accepted press.
    private long previous;

    /// Creates a nonempty chord with a positive timeout.
    public KeyChordMatcher(long timeoutNanos, KeyStroke... strokes) {
        if (timeoutNanos <= 0 || strokes.length == 0) throw new IllegalArgumentException("Invalid chord");
        this.timeoutNanos = timeoutNanos;
        this.strokes = List.of(strokes);
    }

    /// Abandons an in-progress match.
    public void reset() {
        index = 0;
    }

    /// Returns true once on completion. Composition cancels any pending prefix.
    public boolean matches(KeyEvent event, boolean hasPreedit) {
        if (hasPreedit) {
            reset();
            return false;
        }
        if (event.action() != KeyAction.DOWN) return false;
        if (index != 0 && isModifier(event.physicalKey())) return false;
        long elapsed = event.timestampNanos() - previous;
        if (index != 0 && (elapsed < 0 || elapsed > timeoutNanos || !strokes.get(index).matches(event))) {
            reset();
        }
        if (!strokes.get(index).matches(event)) return false;
        previous = event.timestampNanos();
        if (++index < strokes.size()) return false;
        reset();
        return true;
    }

    /// Returns true for standalone modifier presses that should not abort an active chord prefix.
    private static boolean isModifier(PhysicalKey key) {
        return switch (key) {
            case SHIFT, CONTROL, ALT, META -> true;
            default -> false;
        };
    }

    /// Uses the live text target to suspend shortcuts during IME composition.
    public boolean matches(KeyEvent event, UiRuntime runtime) {
        @Nullable FocusTarget focus = runtime.focusManager().currentFocus();
        return matches(event, focus != null && focus.widget() instanceof TextInputClient input && input.hasPreedit());
    }
}
