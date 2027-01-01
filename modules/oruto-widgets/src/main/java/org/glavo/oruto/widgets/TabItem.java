package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A stable page identity, optional custom header builder, and lazily mounted content.
@NotNullByDefault
public record TabItem<K>(K key, String label, @Nullable StandardIcon icon, boolean disabled,
                         Supplier<? extends WidgetSource> content, boolean closable,
                         @Nullable Supplier<? extends WidgetSource> headerBuilder) {
    /// Requires a key, an accessible label and a content factory.
    public TabItem {
        Objects.requireNonNull(key);
        Objects.requireNonNull(label);
        Objects.requireNonNull(content);
    }

    /// Retains the original non-closable constructor without a custom header.
    public TabItem(K key, String label, @Nullable StandardIcon icon, boolean disabled,
                   Supplier<? extends WidgetSource> content) {
        this(key, label, icon, disabled, content, false, null);
    }

    /// Retains the 6-argument constructor without a custom header.
    public TabItem(K key, String label, @Nullable StandardIcon icon, boolean disabled,
                   Supplier<? extends WidgetSource> content, boolean closable) {
        this(key, label, icon, disabled, content, closable, null);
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

    /// Creates an enabled tab with a custom header widget subtree and accessible label.
    public static <K> TabItem<K> ofHeader(K key, String accessibleLabel,
                                          Supplier<? extends WidgetSource> header,
                                          Supplier<? extends WidgetSource> content) {
        Objects.requireNonNull(header, "header");
        return new TabItem<>(key, accessibleLabel, null, false, content, false, header);
    }

    /// Creates a closable tab with a custom header widget subtree and accessible label.
    public static <K> TabItem<K> closableHeader(K key, String accessibleLabel,
                                                Supplier<? extends WidgetSource> header,
                                                Supplier<? extends WidgetSource> content) {
        Objects.requireNonNull(header, "header");
        return new TabItem<>(key, accessibleLabel, null, false, content, true, header);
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
    public TabItem<K> withClosable(boolean value) {
        return new TabItem<>(key, label, icon, disabled, content, value, headerBuilder);
    }

    /// Changes the leading glyph.
    public TabItem<K> withIcon(@Nullable StandardIcon value) {
        return new TabItem<>(key, label, value, disabled, content, closable, headerBuilder);
    }

    /// Changes availability.
    public TabItem<K> withDisabled(boolean value) {
        return new TabItem<>(key, label, icon, value, content, closable, headerBuilder);
    }

    /// Replaces or clears the custom header builder.
    public TabItem<K> withHeader(@Nullable Supplier<? extends WidgetSource> header) {
        return new TabItem<>(key, label, icon, disabled, content, closable, header);
    }
}
