package cloud.oruto.core.host;

import cloud.oruto.spi.clipboard.ClipboardCapability;
import java.util.IdentityHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.NotNullByDefault;

/// Shares one native clipboard listener across a host's windows and popups.
@NotNullByDefault
final class ClipboardSubscriptions {
    /// Only capabilities with live sessions are retained.
    private static final IdentityHashMap<ClipboardCapability,
            CopyOnWriteArrayList<Runnable>> LISTENERS = new IdentityHashMap<>();

    /// Static operations only.
    private ClipboardSubscriptions() {}

    /// Registers a platform-thread observer and returns its removal action.
    static synchronized Runnable observe(ClipboardCapability source, Runnable listener) {
        var observers = LISTENERS.computeIfAbsent(source, capability -> {
            var group = new CopyOnWriteArrayList<Runnable>();
            capability.setChangeListener(() -> group.forEach(Runnable::run));
            return group;
        });
        observers.add(listener);
        return () -> {
            synchronized (ClipboardSubscriptions.class) {
                if (observers.remove(listener) && observers.isEmpty()) {
                    LISTENERS.remove(source);
                    source.setChangeListener(null);
                }
            }
        };
    }
}
