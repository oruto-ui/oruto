package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A stable page identity and its lazily mounted content.
@NotNullByDefault
public record TabItem<K>(K key, String label, @Nullable StandardIcon icon, boolean disabled,
                         Supplier<? extends WidgetSource> content, boolean closable) {
    /// Requires a key, an accessible label and a content factory.
    public TabItem {
        Objects.requireNonNull(key);
        Objects.requireNonNull(label);
        Objects.requireNonNull(content);
    }

    /// Creates an enabled, text-only tab from a reusable {@link WidgetSpec}.
    public static <K> TabItem<K> of(K key, String label, WidgetSpec content) {
        Objects.requireNonNull(content, "content");
        return new TabItem<>(key, label, null, false, () -> content);
    }

    /// Creates an enabled, text-only tab from a lazy content factory.
    public static <K> TabItem<K> of(K key, String label, Supplier<? extends WidgetSource> content) {
        return new TabItem<>(key, label, null, false, content);
    }

    /// Retains the original non-closable constructor.
    public TabItem(K key, String label, @Nullable StandardIcon icon, boolean disabled,
                   Supplier<? extends WidgetSource> content) {
        this(key, label, icon, disabled, content, false);
    }

    /// Creates a closable tab from a reusable {@link WidgetSpec}.
    public static <K> TabItem<K> closable(K key, String label, WidgetSpec content) {
        Objects.requireNonNull(content, "content");
        return new TabItem<>(key, label, null, false, () -> content, true);
    }

    /// Creates a tab that can request closure.
    public static <K> TabItem<K> closable(K key, String label, Supplier<? extends WidgetSource> content) {
        return new TabItem<>(key, label, null, false, content, true);
    }

    /// Changes close eligibility.
    public TabItem<K> withClosable(boolean value) { return new TabItem<>(key, label, icon, disabled, content, value); }
    /// Changes the leading glyph.
    public TabItem<K> withIcon(@Nullable StandardIcon value) { return new TabItem<>(key, label, value, disabled, content, closable); }
    /// Changes availability.
    public TabItem<K> withDisabled(boolean value) { return new TabItem<>(key, label, icon, value, content, closable); }
}
