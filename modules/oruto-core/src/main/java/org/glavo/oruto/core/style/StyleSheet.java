package org.glavo.oruto.core.style;

import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.EnvironmentKey;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, shareable declarations. Reactive bindings are subscribed per mount.
@NotNullByDefault
public final class StyleSheet {
    /// No local overrides.
    public static final StyleSheet EMPTY = new StyleSheet(List.of(), Map.of(), Map.of());

    /// Builds an immutable stylesheet from the declarations applied by {@code configurer}.
    public static StyleSheet of(Consumer<StyleBuilder> configurer) {
        Objects.requireNonNull(configurer, "configurer");
        var builder = new StyleBuilder();
        configurer.accept(builder);
        return builder.build();
    }
    /// Defaults used when there is no inherited or local value.
    public static final EnvironmentKey<StyleSheet> THEME = EnvironmentKey.of(() -> EMPTY);
    /// Highest-priority overrides when high contrast is enabled.
    public static final EnvironmentKey<StyleSheet> FORCED_COLORS = EnvironmentKey.of(() -> EMPTY);

    /// Precedence increases with layer ordinal.
    @NotNullByDefault
    enum Layer {
        /// Defaults supplied by the sheet.
        THEME,
        /// Named or reusable style variation.
        VARIANT,
        /// Local property values and bindings.
        INLINE,
        /// High-contrast policy.
        FORCED
    }

    /// A declaration matches when every required pseudo-state is active.
    @NotNullByDefault
    record Rule<T>(StyleKey<T> key, Layer layer, int required, Supplier<? extends T> value, boolean dynamic) {
        /// A larger combination wins within a layer. Later declarations settle ties.
        boolean overrides(Rule<?> previous) {
            return layer != previous.layer ? layer.ordinal() > previous.layer.ordinal()
                    : Integer.bitCount(required) >= Integer.bitCount(previous.required);
        }
    }

    /// Declarations in source order.
    final @Unmodifiable List<Rule<?>> rules;
    /// Per-key transition parameters.
    final @Unmodifiable Map<StyleKey<?>, TransitionSpec> transitions;

    /// Independent declarations keyed by part identity.
    final @Unmodifiable Map<PartId, StyleSheet> parts;

    /// Whether the sheet contains part declarations.
    boolean hasParts() {
        return !parts.isEmpty();
    }

    /// Declarations targeting one identity.
    StyleSheet partSheet(PartId part) {
        return parts.getOrDefault(part, EMPTY);
    }

    /// Takes an independent snapshot of a builder.
    StyleSheet(List<Rule<?>> rules, Map<StyleKey<?>, TransitionSpec> transitions, Map<PartId, StyleSheet> parts) {
        this.parts = Map.copyOf(parts);
        this.rules = List.copyOf(rules);
        this.transitions = Map.copyOf(transitions);
    }
}
