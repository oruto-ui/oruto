package cloud.oruto.core.host;

import cloud.oruto.spi.host.SystemAppearance;
import cloud.oruto.spi.host.SystemAppearanceCapability;
import java.util.IdentityHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Shares one native preference listener across a host's windows and popups.
@NotNullByDefault
final class AppearanceSubscriptions {
    /// Only capabilities with live sessions are retained.
    private static final IdentityHashMap<SystemAppearanceCapability,
            CopyOnWriteArrayList<Consumer<SystemAppearance>>> LISTENERS = new IdentityHashMap<>();

    /// Static operations only.
    private AppearanceSubscriptions() {}

    /// Registers a platform-thread observer and returns its removal action.
    static synchronized Runnable observe(SystemAppearanceCapability source, Consumer<SystemAppearance> listener) {
        var observers = LISTENERS.computeIfAbsent(source, capability -> {
            var group = new CopyOnWriteArrayList<Consumer<SystemAppearance>>();
            capability.setListener(value -> group.forEach(callback -> callback.accept(value)));
            return group;
        });
        observers.add(listener);
        return () -> {
            synchronized (AppearanceSubscriptions.class) {
                if (observers.remove(listener) && observers.isEmpty()) {
                    LISTENERS.remove(source);
                    source.setListener(null);
                }
            }
        };
    }
}
