package org.glavo.oruto.core.host;

import java.util.IdentityHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shares one native capability listener across a host's windows and popups.
@NotNullByDefault
final class SharedCapabilitySubscription<C, L> {
    /// Installs or clears the underlying native callback on a capability.
    @FunctionalInterface
    @NotNullByDefault
    interface Installer<C, L> {
        /// Binds {@code listener} or removes the callback when {@code null}.
        void install(C capability, @Nullable L listener);
    }

    /// Only capabilities with live sessions are retained.
    private final IdentityHashMap<C, CopyOnWriteArrayList<L>> listeners = new IdentityHashMap<>();
    /// Adapts a fan-out observer list into one capability listener.
    private final Function<CopyOnWriteArrayList<L>, L> multiplexer;
    /// Installs or clears the capability listener.
    private final Installer<C, L> installer;

    /// Creates a shared subscription registry for one capability type.
    SharedCapabilitySubscription(Function<CopyOnWriteArrayList<L>, L> multiplexer, Installer<C, L> installer) {
        this.multiplexer = multiplexer;
        this.installer = installer;
    }

    /// Registers a platform-thread observer and returns its removal action.
    synchronized Runnable observe(C source, L listener) {
        var observers = listeners.computeIfAbsent(source, capability -> {
            var group = new CopyOnWriteArrayList<L>();
            installer.install(capability, multiplexer.apply(group));
            return group;
        });
        observers.add(listener);
        return () -> {
            synchronized (this) {
                if (observers.remove(listener) && observers.isEmpty()) {
                    listeners.remove(source);
                    installer.install(source, null);
                }
            }
        };
    }
}
