package org.glavo.oruto.theme;

import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.ControlSkinProvider;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable factories keyed by concrete control class. Each control owns its skin instance.
@NotNullByDefault
public final class SkinRegistry implements ControlSkinProvider {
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
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(factory, "factory");
        if (Objects.equals(factories.get(type), factory)) return this;
        var copy = new HashMap<>(factories);
        copy.put(type, factory);
        return new SkinRegistry(copy);
    }

    /// Installs a presentation factory for a raw generic control class without requiring unchecked cast helpers.
    public SkinRegistry withRaw(Class<?> type, Supplier<? extends ControlSkin<?>> factory) {
        var copy = new HashMap<>(factories);
        copy.put(Objects.requireNonNull(type, "type"), Objects.requireNonNull(factory, "factory"));
        return new SkinRegistry(copy);
    }

    /// Installs a shared fallback skin factory keyed by a base class or behavioral contract interface
    /// returned from {@link Control#skinRegistrationType()}.
    public SkinRegistry withBase(Class<?> type, Supplier<? extends ControlSkin<Control<?, ?>>> factory) {
        var copy = new HashMap<>(factories);
        copy.put(type, Objects.requireNonNull(factory));
        return new SkinRegistry(copy);
    }

    /// Returns a registry containing all entries from this registry plus any entries from {@code overrides}
    /// (with {@code overrides} taking precedence on duplicate keys).
    public SkinRegistry merge(SkinRegistry overrides) {
        Objects.requireNonNull(overrides, "overrides");
        if (overrides.factories.isEmpty()) return this;
        if (factories.isEmpty()) return overrides;
        var copy = new HashMap<>(factories);
        copy.putAll(overrides.factories);
        return new SkinRegistry(copy);
    }

    /// Creates the registered presentation or keeps the supplied fallback.
    @Override
    public <C extends Control<?, ?>> ControlSkin<C> resolve(C control, ControlSkin<C> fallback) {
        return create(control, fallback);
    }

    /// Resolves an exact type, or its declared {@link Control#skinRegistrationType()}, without reflection.
    @SuppressWarnings("unchecked")
    public <C extends Control<?, ?>> ControlSkin<C> create(C control, ControlSkin<C> fallback) {
        @Nullable var factory = factories.get(control.getClass());
        if (factory == null) {
            Class<?> base = control.skinRegistrationType();
            if (base != control.getClass()) factory = factories.get(base);
        }
        return factory == null ? fallback : (ControlSkin<C>) Objects.requireNonNull(factory.get());
    }
}
