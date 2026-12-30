package org.glavo.oruto.core.control;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable, zero-reflection layered keybinding table for a concrete {@link Control}.
///
/// Unmodified controls share {@code static final} instances with zero per-control allocation.
@NotNullByDefault
public final class InputMap<C extends Control<?, ?>> {
    /// Outcome of evaluating layered input maps against a keyboard event.
    @NotNullByDefault
    public enum Resolution {
        /// A matching action binding handled the event.
        HANDLED,
        /// An explicit {@link Unbound} tombstone suppressed lower layers without running an action.
        SUPPRESSED,
        /// No binding matched in any layer.
        UNMATCHED
    }

    /// Entry stored per {@link KeyPattern}.
    @NotNullByDefault
    public sealed interface Binding<C extends Control<?, ?>> permits Action, Unbound {}

    /// Action handler entry.
    @NotNullByDefault
    public record Action<C extends Control<?, ?>>(
            BiConsumer<C, RoutedEventContext<KeyEvent>> handler,
            boolean claimsShortcutOverride
    ) implements Binding<C> {
        /// Validates the handler.
        public Action {
            Objects.requireNonNull(handler, "handler");
        }
    }

    /// Explicit suppression tombstone preventing lower-priority layers from firing.
    @NotNullByDefault
    public record Unbound<C extends Control<?, ?>>() implements Binding<C> {}

    /// Immutable entry table preserving insertion order for deterministic tie-breaking.
    private final Map<KeyPattern, Binding<C>> bindings;

    /// Constructs an immutable map from a defensively copied table.
    private InputMap(Map<KeyPattern, Binding<C>> bindings) {
        this.bindings = Map.copyOf(bindings);
    }

    /// Starts building a new immutable {@link InputMap}.
    public static <C extends Control<?, ?>> Builder<C> builder() {
        return new Builder<>();
    }

    /// Returns the best matching binding inside this single layer (highest modifier specificity wins).
    public @Nullable Binding<C> match(KeyEvent event, int primaryModifierMask) {
        @Nullable Binding<C> best = null;
        int bestSpecificity = -1;
        for (var entry : bindings.entrySet()) {
            var pattern = entry.getKey();
            if (!pattern.matches(event, primaryModifierMask)) continue;
            int specificity = pattern.modifiers().specificity();
            if (specificity > bestSpecificity) {
                bestSpecificity = specificity;
                best = entry.getValue();
            }
        }
        return best;
    }

    /// Evaluates {@code USER_OVERRIDE -> PLATFORM_PRESET -> CONTROL_DEFAULT} in strict priority order.
    ///
    /// Stops immediately on the highest-priority layer containing a match (including {@link Unbound}).
    public static <C extends Control<?, ?>> Resolution resolveAndDispatch(
            C control,
            RoutedEventContext<KeyEvent> cx,
            int primaryModifierMask,
            @Nullable InputMap<C> userOverride,
            @Nullable InputMap<C> platformPreset,
            @Nullable InputMap<C> controlDefault
    ) {
        var event = cx.event();
        @Nullable Binding<C> matched = findHighest(event, primaryModifierMask,
                userOverride, platformPreset, controlDefault);
        if (matched == null) return Resolution.UNMATCHED;
        if (matched instanceof Unbound<C>) return Resolution.SUPPRESSED;
        var action = (Action<C>) matched;
        action.handler().accept(control, cx);
        return Resolution.HANDLED;
    }

    /// Reports whether the highest-priority matching binding claims {@code ShortcutOverrideEvent}.
    public static <C extends Control<?, ?>> boolean claimsShortcutOverride(
            KeyEvent event,
            int primaryModifierMask,
            @Nullable InputMap<C> userOverride,
            @Nullable InputMap<C> platformPreset,
            @Nullable InputMap<C> controlDefault
    ) {
        @Nullable Binding<C> matched = findHighest(event, primaryModifierMask,
                userOverride, platformPreset, controlDefault);
        return matched instanceof Action<C> action && action.claimsShortcutOverride();
    }

    /// Resolves the highest-priority layer containing a matching binding or tombstone.
    private static <C extends Control<?, ?>> @Nullable Binding<C> findHighest(
            KeyEvent event,
            int primaryModifierMask,
            @Nullable InputMap<C> userOverride,
            @Nullable InputMap<C> platformPreset,
            @Nullable InputMap<C> controlDefault
    ) {
        if (userOverride != null) {
            var m = userOverride.match(event, primaryModifierMask);
            if (m != null) return m;
        }
        if (platformPreset != null) {
            var m = platformPreset.match(event, primaryModifierMask);
            if (m != null) return m;
        }
        if (controlDefault != null) {
            return controlDefault.match(event, primaryModifierMask);
        }
        return null;
    }

    /// Fluent builder producing an immutable {@link InputMap}.
    @NotNullByDefault
    public static final class Builder<C extends Control<?, ?>> {
        /// Pending bindings in insertion order.
        private final LinkedHashMap<KeyPattern, Binding<C>> entries = new LinkedHashMap<>();

        private Builder() {}

        /// Binds {@code pattern} to an event-aware handler.
        public Builder<C> bind(KeyPattern pattern, BiConsumer<C, RoutedEventContext<KeyEvent>> handler) {
            entries.put(Objects.requireNonNull(pattern, "pattern"), new Action<>(handler, false));
            return this;
        }

        /// Binds {@code pattern} to a simple action that automatically calls {@code cx.preventDefault()}.
        public Builder<C> bind(KeyPattern pattern, Consumer<C> action) {
            Objects.requireNonNull(action, "action");
            return bind(pattern, (control, cx) -> {
                action.accept(control);
                cx.preventDefault();
            });
        }

        /// Binds {@code pattern} to a handler that claims {@code ShortcutOverrideEvent} ahead of window accelerators.
        public Builder<C> bindWithOverride(KeyPattern pattern, BiConsumer<C, RoutedEventContext<KeyEvent>> handler) {
            entries.put(Objects.requireNonNull(pattern, "pattern"), new Action<>(handler, true));
            return this;
        }

        /// Places an explicit {@link Unbound} tombstone suppressing lower-priority layers.
        public Builder<C> unbind(KeyPattern pattern) {
            entries.put(Objects.requireNonNull(pattern, "pattern"), new Unbound<>());
            return this;
        }

        /// Builds an immutable shareable {@link InputMap}.
        public InputMap<C> build() {
            return new InputMap<>(entries);
        }
    }
}
