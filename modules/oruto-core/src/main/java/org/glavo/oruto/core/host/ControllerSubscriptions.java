package org.glavo.oruto.core.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.util.*;
import org.glavo.oruto.spi.host.PlatformHost;
import java.util.function.Consumer;

/// One driver subscription per host, released with its final window.
@NotNullByDefault
final class ControllerSubscriptions implements ControllerListener {
    /// Host identities across independent UI threads.
    private static final Map<Object, ControllerSubscriptions> HOSTS = new IdentityHashMap<>();
    /// Capability identity isolates independent browser tabs hosted by the same event loop.
    private final Object key;
    /// Selected input provider.
    final @Nullable ControllerCapability capability;
    /// Snapshot supports window closure inside a callback and cross-thread driver delivery.
    private volatile @Unmodifiable List<ControllerRouter> windows = List.of();

    /// Mirrors share the same stream for the owner and any active popup.
    ControllerSubscriptions(ControllerSubscriptions owner) {
        key = owner;
        capability = null;
    }

    /// Selects a replacement provider or falls back to the host.
    private ControllerSubscriptions(PlatformHost host, @Nullable ControllerCapability nativeInput, Object key) {
        this.key = key;
        @Nullable var provider = ServiceLoader.load(ControllerProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(ControllerProvider::isAvailable).max(Comparator.comparingInt(ControllerProvider::priority)).orElse(null);
        capability = provider != null && (provider.suppressesOsDrivers() || nativeInput == null)
                ? provider.create(host.eventLoop()) : nativeInput;
    }

    /// Attaches the first listener on the platform thread.
    static ControllerSubscriptions attach(PlatformHost host, ControllerRouter router) {
        ControllerSubscriptions group;
        @Nullable var nativeInput = host.queryCapability(ControllerCapability.class);
        Object key = nativeInput == null ? host : nativeInput;
        synchronized (HOSTS) {
            group = HOSTS.computeIfAbsent(key, identity -> new ControllerSubscriptions(host, nativeInput, identity));
        }
        int count;
        synchronized (group) {
            var next = new ArrayList<>(group.windows);
            next.add(router);
            group.windows = List.copyOf(next);
            count = next.size();
        }
        try {
            if (count == 1 && group.capability != null) group.capability.setListener(group);
            return group;
        } catch (RuntimeException | Error failure) {
            group.remove(router);
            throw failure;
        }
    }

    /// Stops hardware polling at the final unsubscribe.
    void remove(ControllerRouter router) {
        boolean empty;
        synchronized (this) {
            windows = windows.stream().filter(window -> window != router).toList();
            empty = windows.isEmpty();
        }
        if (!empty) return;
        synchronized (HOSTS) { HOSTS.remove(key, this); }
        if (capability != null) capability.setListener(null);
    }

    /// Enters each window's input batch.
    private void send(Consumer<ControllerRouter> event) {
        var targets = key instanceof ControllerSubscriptions owner ? owner.windows : windows;
        for (var window : targets) window.enqueue(event);
    }

    /// Forwards the device event.
    @Override public void onConnected(ControllerInfo info) {
        send(listener -> listener.onConnected(info));
    }

    /// Forwards the device event.
    @Override public void onDisconnected(long id) {
        send(listener -> listener.onDisconnected(id));
    }

    /// Forwards the device event.
    @Override public void onButtonChanged(long id, GamepadButton button, boolean pressed, long time) {
        send(listener -> listener.onButtonChanged(id, button, pressed, time));
    }

    /// Forwards the device event.
    @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long time) {
        send(listener -> listener.onAxisChanged(id, axis, value, time));
    }

    /// Forwards the device event.
    @Override public void onNavigationAction(long id, UiNavigationAction action, boolean repeat, long time) {
        send(listener -> listener.onNavigationAction(id, action, repeat, time));
    }

    /// Forwards the device event.
    @Override public void onBatteryChanged(long id, int percent, boolean charging) {
        send(listener -> listener.onBatteryChanged(id, percent, charging));
    }
}
