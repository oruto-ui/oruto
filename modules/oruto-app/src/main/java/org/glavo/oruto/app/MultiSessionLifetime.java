package org.glavo.oruto.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.AppActivationQueue;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Server application lifetime used exclusively in {@code WebSessionMode.PER_TAB_INDEPENDENT} isolated multi-tab mode.
@NotNullByDefault
public final class MultiSessionLifetime implements AppLifetime {
    /// Server host accepting independent client sessions.
    private final PlatformHost serverHost;
    /// Shared fonts, codecs, and preloaded image catalog shared across all browser sessions.
    private final SharedAppAssets sharedAssets;
    /// Optional server-level activation capability.
    private final @Nullable AppActivationCapability activationCapability;
    /// Effect scope closed when the server shuts down.
    private final EffectScope scope = new EffectScope();
    /// Reactive server lifecycle state.
    private final Signal<AppLifecycleState> state = Signal.of(AppLifecycleState.ACTIVE);
    /// Buffers cold-start activation events until a listener registers via {@link #onActivation}.
    private final AppActivationQueue activationQueue = new AppActivationQueue();
    /// Active activation listeners.
    private final List<Consumer<AppActivationEvent>> activationListeners = new ArrayList<>();
    /// Listeners notified whenever a new isolated browser session context is created.
    private final List<Consumer<AppContext>> sessionCreatedListeners = new ArrayList<>();
    /// Prevents duplicate teardown.
    private boolean closed;

    /// Constructs a multi-session lifetime owning {@code serverHost} callbacks and sharing {@code sharedAssets}.
    MultiSessionLifetime(PlatformHost serverHost, SharedAppAssets sharedAssets) {
        this.serverHost = Objects.requireNonNull(serverHost, "serverHost");
        this.sharedAssets = Objects.requireNonNull(sharedAssets, "sharedAssets");
        this.activationCapability = serverHost.queryCapability(AppActivationCapability.class);
        if (activationCapability != null) {
            activationCapability.setListener(this::handleHostActivation);
        }
    }

    /// Forwards host activation events into {@link #state} and local listeners.
    private void handleHostActivation(AppActivationEvent event) {
        if (closed) return;
        if (event instanceof AppActivationEvent.Foreground && state.peek() != AppLifecycleState.STOPPING) {
            state.set(AppLifecycleState.ACTIVE);
        } else if (event instanceof AppActivationEvent.Background && state.peek() != AppLifecycleState.STOPPING) {
            state.set(AppLifecycleState.BACKGROUND);
        }
        synchronized (activationListeners) {
            if (activationListeners.isEmpty()) {
                activationQueue.emit(event);
                return;
            }
            for (var listener : List.copyOf(activationListeners)) {
                listener.accept(event);
            }
        }
    }

    /// Returns the reactive effect scope bound to this multi-session server lifetime.
    @Override
    public EffectScope scope() {
        return scope;
    }

    /// Returns the reactive lifecycle state of this multi-session server.
    @Override
    public ReadableSignal<AppLifecycleState> lifecycleState() {
        return state;
    }

    /// Subscribes to server-level activation events, draining any queued cold-start events immediately.
    @Override
    public Subscription onActivation(Consumer<AppActivationEvent> listener) {
        Objects.requireNonNull(listener, "listener");
        boolean first;
        synchronized (activationListeners) {
            first = activationListeners.isEmpty();
            activationListeners.add(listener);
        }
        if (first) {
            activationQueue.setListener(listener);
            activationQueue.setListener(null);
        }
        return () -> {
            synchronized (activationListeners) {
                activationListeners.remove(listener);
            }
        };
    }

    /// Registers a listener invoked whenever an isolated per-tab {@link AppContext} is created.
    public void onSessionCreated(Consumer<AppContext> listener) {
        Objects.requireNonNull(listener, "listener");
        synchronized (sessionCreatedListeners) {
            sessionCreatedListeners.add(listener);
        }
    }

    /// Invokes all registered {@link #onSessionCreated} listeners for a newly mounted tab context.
    void notifySessionCreated(AppContext context) {
        Objects.requireNonNull(context, "context");
        List<Consumer<AppContext>> snapshot;
        synchronized (sessionCreatedListeners) {
            snapshot = List.copyOf(sessionCreatedListeners);
        }
        for (var listener : snapshot) {
            listener.accept(context);
        }
    }

    /// Returns the shared asset catalog shared across all isolated browser sessions.
    public SharedAppAssets sharedAssets() {
        return sharedAssets;
    }

    /// Initiates graceful server drain and requests event-loop exit.
    public void drainAndShutdown() {
        state.set(AppLifecycleState.STOPPING);
        serverHost.eventLoop().requestExit();
    }

    /// Marks the server lifetime stopping, detaches callbacks, and closes {@link #scope()}.
    void close() {
        if (closed) return;
        closed = true;
        state.set(AppLifecycleState.STOPPING);
        if (activationCapability != null) {
            activationCapability.setListener(null);
        }
        activationQueue.close();
        synchronized (activationListeners) {
            activationListeners.clear();
        }
        synchronized (sessionCreatedListeners) {
            sessionCreatedListeners.clear();
        }
        scope.close();
    }
}
