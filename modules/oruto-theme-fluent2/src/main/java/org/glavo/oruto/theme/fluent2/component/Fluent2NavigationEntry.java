package org.glavo.oruto.theme.fluent2.component;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Hierarchical navigation entry model consumed by {@link Fluent2NavigationViewWidget}.
///
/// @param <K> navigation destination key type
@NotNullByDefault
public sealed interface Fluent2NavigationEntry<K>
        permits Fluent2NavigationEntry.Item, Fluent2NavigationEntry.Header, Fluent2NavigationEntry.Separator {

    /// Creates a selectable destination entry without an icon.
    static <K> Item<K> item(K key, String label) {
        return new Item<>(Objects.requireNonNull(key, "key"), Objects.requireNonNull(label, "label"),
                null, null, false, List.of());
    }

    /// Creates a selectable destination entry with a leading vector icon.
    static <K> Item<K> item(K key, String label, @Nullable StandardIcon icon) {
        return new Item<>(Objects.requireNonNull(key, "key"), Objects.requireNonNull(label, "label"),
                icon, null, false, List.of());
    }

    /// Creates a non-selectable section heading hidden in compact rail mode.
    static <K> Header<K> header(String title) {
        return new Header<>(Objects.requireNonNull(title, "title"));
    }

    /// Creates a subtle horizontal or vertical separator hairline.
    static <K> Separator<K> separator() {
        return new Separator<>();
    }

    /// Selectable navigation destination with optional icon, trailing badge, and nested children.
    ///
    /// @param key unique destination key
    /// @param label visible display label
    /// @param icon optional leading icon glyph
    /// @param badge optional trailing badge spec
    /// @param disabled whether interaction is disabled
    /// @param children nested child entries forming a collapsible group when non-empty
    @NotNullByDefault
    record Item<K>(
            K key,
            String label,
            @Nullable StandardIcon icon,
            @Nullable WidgetSpec badge,
            boolean disabled,
            @Unmodifiable List<Fluent2NavigationEntry<K>> children
    ) implements Fluent2NavigationEntry<K> {
        /// Defensively copies nested child entries.
        public Item {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(label, "label");
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }

        /// Returns a copy with an optional trailing badge spec.
        public Item<K> badge(@Nullable WidgetSpec value) {
            return new Item<>(key, label, icon, value, disabled, children);
        }

        /// Returns a copy controlling whether this entry is disabled.
        public Item<K> disabled(boolean value) {
            return new Item<>(key, label, icon, badge, value, children);
        }

        /// Returns a copy attaching nested child entries for hierarchical navigation.
        @SafeVarargs
        public final Item<K> children(Fluent2NavigationEntry<K>... nested) {
            var copy = new java.util.ArrayList<Fluent2NavigationEntry<K>>(nested.length);
            for (var entry : nested) copy.add(Objects.requireNonNull(entry, "entry"));
            return new Item<>(key, label, icon, badge, disabled, copy);
        }

        /// Returns a copy attaching nested child entries from a list.
        public Item<K> children(List<Fluent2NavigationEntry<K>> nested) {
            return new Item<>(key, label, icon, badge, disabled, nested);
        }
    }

    /// Non-selectable section heading row.
    ///
    /// @param title section label
    @NotNullByDefault
    record Header<K>(String title) implements Fluent2NavigationEntry<K> {
        /// Validates non-null heading text.
        public Header {
            Objects.requireNonNull(title, "title");
        }
    }

    /// Subtle divider hairline separating groups of navigation entries.
    @NotNullByDefault
    record Separator<K>() implements Fluent2NavigationEntry<K> {}
}
