package cloud.oruto.core.host;

import cloud.oruto.spi.host.SystemPowerState;
import cloud.oruto.spi.host.SystemPowerCapability;
import java.util.IdentityHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Shares one native power listener across a host's windows and popups.
@NotNullByDefault
final class PowerSubscriptions {
    /// Only capabilities with live sessions are retained.
    private static final IdentityHashMap<SystemPowerCapability,
            CopyOnWriteArrayList<Consumer<SystemPowerState>>> LISTENERS = new IdentityHashMap<>();

    /// Static operations only.
    private PowerSubscriptions() {}

    /// Registers a platform-thread observer and returns its removal action.
    static synchronized Runnable observe(SystemPowerCapability source, Consumer<SystemPowerState> listener) {
        var observers = LISTENERS.computeIfAbsent(source, capability -> {
            var group = new CopyOnWriteArrayList<Consumer<SystemPowerState>>();
            capability.setListener(value -> group.forEach(callback -> callback.accept(value)));
            return group;
        });
        observers.add(listener);
        return () -> {
            synchronized (PowerSubscriptions.class) {
                if (observers.remove(listener) && observers.isEmpty()) {
                    LISTENERS.remove(source);
                    source.setListener(null);
                }
            }
        };
    }
}
