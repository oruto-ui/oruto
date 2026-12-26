package org.glavo.oruto.platform.xdg.internal.portal;

import org.glavo.oruto.platform.xdg.internal.dbus.DbusConnection;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusMessage;
import org.glavo.oruto.platform.xdg.internal.dbus.DbusValue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Correlates portal responses, including signals arriving before the method return.
@NotNullByDefault
final class PortalRequests {
    /// Shared portal destination.
    static final String SERVICE = "org.freedesktop.portal.Desktop";
    /// Portal entry point.
    static final String DESKTOP = "/org/freedesktop/portal/desktop";
    /// Request response interface.
    private static final String REQUEST = "org.freedesktop.portal.Request";
    /// Null when the desktop has no session bus.
    private final @Nullable DbusConnection bus;
    /// Includes requests awaiting a response after a successful method return.
    private final Set<CompletableFuture<@Nullable DbusMessage>> pending = ConcurrentHashMap.newKeySet();

    /// Cancels outstanding requests when the host disconnects.
    PortalRequests(@Nullable DbusConnection bus) {
        this.bus = bus;
        if (bus != null) bus.disconnected().whenComplete((_, _) ->
                pending.forEach(result -> result.complete(null)));
    }

    /// Accepts results only from the service that returned the request handle.
    CompletableFuture<@Nullable DbusMessage> invoke(String iface, String method,
            java.util.function.Function<String,DbusValue[]> arguments) {
        return invoke(iface,method,arguments,false);
    }

    /// Optionally preserves service absence for native fallback decisions.
    CompletableFuture<@Nullable DbusMessage> invoke(String iface, String method,
            java.util.function.Function<String,DbusValue[]> arguments, boolean reportUnavailable) {
        if (bus == null) return CompletableFuture.completedFuture(null);
        var result = new CompletableFuture<@Nullable DbusMessage>();
        pending.add(result);
        result.whenComplete((_, _) -> pending.remove(result));
        if (bus.disconnected().isDone()) {
            result.complete(null);
            return result;
        }
        String token = "oruto_" + UUID.randomUUID().toString().replace("-", "");
        String sender = bus.uniqueName().substring(1).replace('.', '_');
        String predicted = DESKTOP + "/request/" + sender + "/" + token;
        var reply = new CompletableFuture<DbusMessage>();
        String rule = "type='signal',sender='" + SERVICE + "',interface='" + REQUEST + "',member='Response'";
        bus.addSignalListener(rule, signal -> {
            if (!REQUEST.equals(signal.iface()) || !"Response".equals(signal.member())) return;
            if (!reply.isDone() && !signal.path().equals(predicted)) return;
            reply.thenAccept(handle -> {
                if (handle.sender().equals(signal.sender()) && handle.body().getFirst().text().equals(signal.path())) {
                    result.complete(signal);
                }
            }).exceptionally(_ -> { result.complete(null); return null; });
        }).thenCompose(remove -> {
            result.whenComplete((_, _) -> remove.run());
            return bus.call(SERVICE, DESKTOP, iface, method, arguments.apply(token));
        }).whenComplete((message, error) -> {
            if (reportUnavailable && error == null && message.type() == 3
                    && Set.of("org.freedesktop.DBus.Error.UnknownMethod","org.freedesktop.DBus.Error.ServiceUnknown",
                            "org.freedesktop.DBus.Error.UnknownInterface","org.freedesktop.DBus.Error.UnknownObject",
                            "org.freedesktop.DBus.Error.NameHasNoOwner").contains(message.errorName())) {
                result.completeExceptionally(new UnsupportedOperationException(message.errorName()));
            } else if (error != null || message.type() != 2 || message.body().size() != 1
                    || !"o".equals(message.body().getFirst().signature())) {
                result.complete(null);
            } else {
                reply.complete(message);
            }
        });
        return result;
    }

}
