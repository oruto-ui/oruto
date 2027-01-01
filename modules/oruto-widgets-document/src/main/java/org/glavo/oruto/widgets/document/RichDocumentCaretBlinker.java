package org.glavo.oruto.widgets.document;

import java.time.Duration;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.environment.Environment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Package-private caret blink scheduler honoring reduced-motion and e-paper display mediums.
@NotNullByDefault
final class RichDocumentCaretBlinker {
    /// Active scheduled blink toggle handle.
    private @Nullable DeadlineHandle handle;
    /// Current caret visibility state.
    private boolean visible = true;

    /// Returns whether the caret is currently visible.
    boolean isVisible() {
        return visible;
    }

    /// Resets the caret to visible and schedules a one-shot {@code DeadlineScheduler} blink toggle.
    void reset(RichDocumentEditorWidget editor, boolean hasFocus) {
        stop(editor, true);
        if (!editor.isMounted() || !hasFocus || editor.isReadOnly()) return;
        var hints = editor.environment().get(Environment.INTERACTION_HINTS);
        boolean reduced = editor.environment().get(Environment.REDUCED_MOTION);
        var medium = editor.environment().get(Environment.DISPLAY_MEDIUM);
        Duration period = hints.effectiveCaretBlinkInterval(reduced, medium);
        if (!period.isPositive()) {
            return;
        }
        scheduleNext(editor, hasFocus, period);
    }

    /// Cancels any active caret blink deadline and resets visibility state.
    void stop(RichDocumentEditorWidget editor, boolean visibleAfter) {
        if (handle != null) {
            handle.cancel();
            handle = null;
        }
        if (visible != visibleAfter) {
            visible = visibleAfter;
            editor.invalidateCaretRect();
        }
    }

    /// Schedules the next caret blink toggle via {@code DeadlineScheduler}.
    private void scheduleNext(RichDocumentEditorWidget editor, boolean hasFocus, Duration period) {
        handle = editor.runtime().deadlines().scheduleAfter(editor.mountScope(), period, () -> {
            handle = null;
            if (!editor.isMounted() || !hasFocus || editor.isReadOnly()) return;
            visible = !visible;
            editor.invalidateCaretRect();
            scheduleNext(editor, hasFocus, period);
        });
    }
}
