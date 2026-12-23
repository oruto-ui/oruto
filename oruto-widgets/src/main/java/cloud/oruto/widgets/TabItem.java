package cloud.oruto.widgets;

import cloud.oruto.core.component.Widget;
import cloud.oruto.widgets.icon.StandardIcon;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A stable page identity and its lazily mounted content.
@NotNullByDefault
@SuppressWarnings("exports")
public record TabItem<K>(K key, String label, @Nullable StandardIcon icon, boolean disabled, Supplier<Widget> content) {
    /// Requires a key, an accessible label and a content factory.
    public TabItem {
        Objects.requireNonNull(key);
        Objects.requireNonNull(label);
        Objects.requireNonNull(content);
    }

    /// Creates an enabled, text-only tab.
    public static <K> TabItem<K> of(K key, String label, Supplier<Widget> content) {
        return new TabItem<>(key, label, null, false, content);
    }
}
