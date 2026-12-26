package org.glavo.oruto.widgets.theme;

import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable factories keyed by concrete control class. Each control owns its skin instance.
@SuppressWarnings("exports")
@NotNullByDefault
public final class SkinRegistry {
    /// Empty registry retaining built-in skins.
    public static final SkinRegistry EMPTY = new SkinRegistry(Map.of());
    /// Type associations established by with.
    private final @Unmodifiable Map<Class<?>, Supplier<?>> factories;

    /// Takes a snapshot of the registered factories.
    private SkinRegistry(Map<Class<?>, Supplier<?>> factories) {
        this.factories = Map.copyOf(factories);
    }

    /// Installs a presentation factory without changing the original registry.
    public <C extends Control<?, ?>> SkinRegistry with(Class<C> type, Supplier<? extends ControlSkin<C>> factory) {
        var copy = new HashMap<>(factories);
        copy.put(type, factory);
        return new SkinRegistry(copy);
    }

    /// Resolves an exact type without reflective construction.
    @SuppressWarnings("unchecked")
    public <C extends Control<?, ?>> ControlSkin<C> create(C control, ControlSkin<C> fallback) {
        @Nullable var factory = factories.get(control.getClass());
        return factory == null ? fallback : (ControlSkin<C>) Objects.requireNonNull(factory.get());
    }
}
