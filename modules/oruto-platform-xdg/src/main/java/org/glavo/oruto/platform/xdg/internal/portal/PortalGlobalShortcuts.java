package org.glavo.oruto.platform.xdg.internal.portal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.xdg.internal.XdgShortcutMapper;
import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.glavo.oruto.spi.shortcut.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;
import static org.glavo.oruto.platform.xdg.internal.portal.PortalRequests.*;

/// One portal session per independently removable shortcut.
@NotNullByDefault
public final class PortalGlobalShortcuts implements GlobalShortcutCapability, AutoCloseable {
    /// Desktop portal interface.
    private static final String IFACE="org.freedesktop.portal.GlobalShortcuts";
    /// Session bus.
    private final DbusConnection bus;
    /// Request correlator.
    private final PortalRequests requests;
    /// Platform dispatcher.
    private final Consumer<Runnable> post;
    /// Optional X11 fallback.
    private final @Nullable GlobalShortcutCapability fallback;
    /// Includes pending authorizations.
    private final Set<Key> keys=ConcurrentHashMap.newKeySet();
    /// Host lifetime.
    private volatile boolean closed;

    /// Dispatches activation on the owner thread.
    public PortalGlobalShortcuts(DbusConnection bus, Consumer<Runnable> post, @Nullable GlobalShortcutCapability fallback) {
        this.bus=bus;
        this.post=post;
        this.fallback=fallback;
        requests=new PortalRequests(bus);
        bus.disconnected().thenRun(this::close);
    }

    /// Successful response dictionary lookup.
    private static @Nullable DbusValue result(@Nullable DbusMessage message,String name) {
        if (message==null || message.body().size()!=2 || message.body().getFirst().number().intValue()!=0) return null;
        for (var pair:message.body().getLast().items())
            if (pair.items().getFirst().text().equals(name)) return pair.items().getLast().unwrap();
        return null;
    }

    /// Never falls back after a refusal or cancellation.
    @Override public CompletableFuture<@Nullable GlobalShortcutHandle> registerShortcut(GlobalShortcut spec,Runnable action) {
        if (closed) return CompletableFuture.completedFuture(null);
        var key=new Key(spec,Objects.requireNonNull(action));
        keys.add(key);
        requests.invoke(IFACE,"CreateSession",token -> new DbusValue[]{array("{sv}",List.of(
                entry(s("handle_token"),v(s(token))),entry(s("session_handle_token"),v(s("session_"+token)))))},true)
                .thenCompose(key::bind).whenComplete((response,error) -> {
                    try {
                        @Nullable var bound=result(response,"shortcuts");
                        if (error==null && bound!=null && bound.items().stream().anyMatch(pair ->
                                pair.items().getFirst().text().equals(spec.id()))) {
                            key.activate();
                        } else if (fallback!=null && error!=null && (error instanceof UnsupportedOperationException
                                || error.getCause() instanceof UnsupportedOperationException)) {
                            post.accept(() -> {
                                if (!closed && !key.disposed) fallback.registerShortcut(spec,action)
                                        .whenComplete((handle,failure) -> {
                                            if (!key.future.complete(handle) && handle!=null) handle.close();
                                            key.close();
                                        });
                                else key.close();
                            });
                        } else key.close();
                    } catch (RuntimeException malformed) { key.close(); }
                });
        return key.future;
    }

    /// Closes pending and live sessions.
    @Override public void close() {
        closed=true;
        List.copyOf(keys).forEach(Key::close);
    }

    /// One bound portal session.
    @NotNullByDefault
    private final class Key implements GlobalShortcutHandle {
        /// User request.
        final GlobalShortcut spec;
        /// Activation handler.
        final Runnable action;
        /// Authorization result.
        final CompletableFuture<@Nullable GlobalShortcutHandle> future=new CompletableFuture<>();
        /// Session path.
        volatile String path="";
        /// Unique portal sender.
        String sender="";
        /// Signal unsubscription.
        @Nullable Runnable remove;
        /// Registration lifetime.
        volatile boolean disposed;
        /// Binding confirmation.
        volatile boolean active;

        /// Awaiting authorization.
        Key(GlobalShortcut spec,Runnable action) {
            this.spec=spec;
            this.action=action;
            future.whenComplete((_,_) -> { if (future.isCancelled()) close(); });
        }

        /// Subscribes before binding so that activation cannot be missed.
        synchronized CompletableFuture<@Nullable DbusMessage> bind(@Nullable DbusMessage reply) {
            @Nullable var session=result(reply,"session_handle");
            if (session==null || reply==null) return CompletableFuture.completedFuture(null);
            path=session.text();
            sender=reply.sender();
            if (disposed) {
                endSession();
                return CompletableFuture.completedFuture(null);
            }
            String rule="type='signal',sender='"+SERVICE+"',interface='"+IFACE+"',member='Activated'";
            return bus.addSignalListener(rule,this::signal).thenCompose(unsubscribe -> {
                synchronized (this) {
                    if (disposed) { unsubscribe.run(); return CompletableFuture.completedFuture(null); }
                    remove=unsubscribe;
                }
                var options=array("{sv}",List.of(entry(s("description"),v(s(spec.description()))),
                        entry(s("preferred_trigger"),v(s(XdgShortcutMapper.trigger(spec))))));
                return requests.invoke(IFACE,"BindShortcuts",token -> new DbusValue[]{o(path),
                        array("(sa{sv})",List.of(struct(s(spec.id()),options))),s(""),
                        array("{sv}",List.of(entry(s("handle_token"),v(s(token)))) )},true);
            });
        }

        /// Starts delivery only for confirmed bindings.
        synchronized void activate() {
            if (disposed) return;
            active=true;
            future.complete(this);
        }

        /// Rejects unrelated and stale notifications.
        private void signal(DbusMessage message) {
            if (!active || !sender.equals(message.sender())) return;
            if (path.equals(message.path()) && message.iface().equals("org.freedesktop.portal.Session")
                    && message.member().equals("Closed")) { close(); return; }
            if (message.iface().equals(IFACE) && message.member().equals("Activated")
                    && message.body().size()==4 && "o".equals(message.body().get(0).signature())
                    && "s".equals(message.body().get(1).signature()) && path.equals(message.body().get(0).text())
                    && spec.id().equals(message.body().get(1).text()))
                post.accept(() -> { if (active) action.run(); });
        }

        /// Current request.
        @Override public GlobalShortcut shortcut() { return spec; }
        /// Binding state.
        @Override public boolean isActive() { return active; }
        /// Closes the remote session.
        private void endSession() {
            if (!path.isEmpty() && !bus.disconnected().isDone()) bus.call(SERVICE,path,"org.freedesktop.portal.Session","Close");
        }
        /// Cancels pending authorization and closes the portal session.
        @Override public synchronized void close() {
            if (disposed) return;
            disposed=true;
            active=false;
            keys.remove(this);
            if (remove!=null) remove.run();
            endSession();
            future.complete(null);
        }
    }
}
