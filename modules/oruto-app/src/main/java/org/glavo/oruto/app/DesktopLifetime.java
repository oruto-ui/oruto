package org.glavo.oruto.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.host.ShutdownReason;
import org.glavo.oruto.core.host.ShutdownRequest;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.AppActivationQueue;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Multi-window desktop application lifetime used by Win32, macOS, XDG, SDL3, and virtual desktop hosts.
@NotNullByDefault
public final class DesktopLifetime implements AppLifetime {
    /// Owning window manager coordinating top-level windows and shutdown veto requests.
    private final WindowManager windowManager;
    /// Optional host activation capability attached to this lifetime.
    private final @Nullable AppActivationCapability activationCapability;
    /// Effect scope closed when the application shuts down.
    private final EffectScope scope = new EffectScope();
    /// Reactive lifecycle state signal.
    private final Signal<AppLifecycleState> state = Signal.of(AppLifecycleState.ACTIVE);
    /// Buffers cold-start activation events until a user listener registers via {@link #onActivation}.
    private final AppActivationQueue activationQueue = new AppActivationQueue();
    /// Active listeners registered via {@link #onActivation}.
    private final List<Consumer<AppActivationEvent>> activationListeners = new ArrayList<>();
    /// Last exit code passed to {@link #shutdown(int)}.
    private int exitCode;
    /// Prevents duplicate teardown.
    private boolean closed;

    /// Constructs a desktop lifetime wrapping {@code host} and {@code windowManager}.
    DesktopLifetime(PlatformHost host, WindowManager windowManager) {
        this.windowManager = Objects.requireNonNull(windowManager, "windowManager");
        this.activationCapability = host.queryCapability(AppActivationCapability.class);
        if (activationCapability != null) {
            activationCapability.setListener(this::handleHostActivation);
        }
        activationQueue.setListener(null);
    }

    /// Forwards host activation events into {@link #state} and the local queue/listeners.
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

    /// Returns the reactive effect scope bound to this lifetime.
    @Override
    public EffectScope scope() {
        return scope;
    }

    /// Returns the reactive application lifecycle state.
    @Override
    public ReadableSignal<AppLifecycleState> lifecycleState() {
        return state;
    }

    /// Subscribes to activation events and immediately drains any queued cold-start events.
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

    /// Returns the {@link WindowManager} coordinating all top-level windows.
    public WindowManager windowManager() {
        return windowManager;
    }

    /// Returns the active window close policy.
    public WindowClosePolicy closePolicy() {
        return windowManager.closePolicy();
    }

    /// Updates the active window close policy.
    public void setClosePolicy(WindowClosePolicy policy) {
        windowManager.closePolicy(Objects.requireNonNull(policy, "policy"));
    }

    /// Subscribes a cancellable shutdown-veto listener before windows close or the event loop exits.
    public Subscription onShutdownRequested(Consumer<ShutdownRequest> listener) {
        return windowManager.onShutdownRequested(Objects.requireNonNull(listener, "listener"));
    }

    /// Requests graceful shutdown with {@code exitCode}.
    /// Returns {@code false} if a {@link #onShutdownRequested} listener cancelled the shutdown.
    public boolean shutdown(int exitCode) {
        if (closed) return true;
        int prevCode = this.exitCode;
        this.exitCode = exitCode;
        AppLifecycleState prevState = state.peek();
        state.set(AppLifecycleState.STOPPING);
        boolean allowed = windowManager.requestShutdown(ShutdownReason.EXPLICIT_REQUEST);
        if (!allowed) {
            this.exitCode = prevCode;
            state.set(prevState);
        }
        return allowed;
    }

    /// Returns the exit code recorded by the most recent accepted {@link #shutdown(int)} call.
    public int exitCode() {
        return exitCode;
    }

    /// Marks the lifetime stopping, detaches host callbacks, and closes {@link #scope()}.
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
        scope.close();
    }
}
