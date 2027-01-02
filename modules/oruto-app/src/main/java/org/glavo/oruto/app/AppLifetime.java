package org.glavo.oruto.app;

import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.jetbrains.annotations.NotNullByDefault;

/// Sealed application lifetime contract unifying desktop multi-window, single-view embedded/mobile/Wasm/mirror,
/// and isolated multi-session server hosts.
@NotNullByDefault
public sealed interface AppLifetime
        permits DesktopLifetime, SingleViewLifetime, MultiSessionLifetime {
    /// Reactive effect scope bound to this application lifetime; disposed automatically during teardown.
    EffectScope scope();

    /// Reactive lifecycle state of the application.
    ReadableSignal<AppLifecycleState> lifecycleState();

    /// Subscribes to OS activation, foreground/background, deep-link, Open-With, and relaunch events.
    /// Cold-start events queued before registration are drained immediately in FIFO order.
    Subscription onActivation(Consumer<AppActivationEvent> listener);
}
