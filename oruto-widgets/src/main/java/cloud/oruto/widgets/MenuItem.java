package cloud.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Menu entry with an optional visible keyboard hint. An absent action denotes a separator.
@NotNullByDefault
@SuppressWarnings("exports")
public record MenuItem(String label, String shortcut, boolean disabled, @Nullable Runnable action) {
    /// Creates an enabled command.
    public static MenuItem of(String label, Runnable action) {
        return new MenuItem(label, "", false, action);
    }

    /// Separates command groups without introducing a focus stop.
    public static MenuItem separator() {
        return new MenuItem("", "", true, null);
    }
}
