package org.glavo.oruto.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.ShutdownReason;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.AppActivationQueue;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-view application lifetime used by Android, Wasm, Linux KMS/DRM, TUI, Swing embed hosts,
/// and standalone {@code WebSessionMode.MIRROR_SINGLE_WINDOW} hosts.
@NotNullByDefault
public final class SingleViewLifetime implements AppLifetime {
    /// Owning platform host.
    private final PlatformHost host;
    /// Window manager hosting the single primary view surface.
    private final WindowManager windowManager;
    /// Optional host activation capability driving foreground/background and deep-link delivery.
    private final @Nullable AppActivationCapability activationCapability;
    /// Effect scope closed on teardown.
    private final EffectScope scope = new EffectScope();
    /// Reactive lifecycle state signal.
    private final Signal<AppLifecycleState> state;
    /// Buffers cold-start activation events until a listener registers via {@link #onActivation}.
    private final AppActivationQueue activationQueue = new AppActivationQueue();
    /// Active listeners registered via {@link #onActivation}.
    private final List<Consumer<AppActivationEvent>> activationListeners = new ArrayList<>();
    /// Root widget builder registered before mount (or replaced dynamically after mount).
    private @Nullable Function<AppContext, Widget> pendingRootBuilder;
    /// Associated application context, set once {@link AppContext} is constructed.
    private @Nullable AppContext context;
    /// Currently mounted root widget, or {@code null} if not yet mounted.
    private @Nullable Widget mountedRoot;
    /// Prevents duplicate teardown.
    private boolean closed;

    /// Constructs a single-view lifetime bound to {@code host} and {@code windowManager}.
    SingleViewLifetime(PlatformHost host, WindowManager windowManager, AppLifecycleState initialState) {
        this.host = Objects.requireNonNull(host, "host");
        this.windowManager = Objects.requireNonNull(windowManager, "windowManager");
        this.state = Signal.of(Objects.requireNonNull(initialState, "initialState"));
        this.activationCapability = host.queryCapability(AppActivationCapability.class);
        if (activationCapability != null) {
            activationCapability.setListener(this::handleHostActivation);
        }
    }

    /// Associates the owning {@link AppContext} so {@link #setRoot} can build widgets directly.
    void bindContext(AppContext context) {
        this.context = Objects.requireNonNull(context, "context");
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

    /// Updates lifecycle state directly from host visibility callbacks (e.g., Wasm {@code visibilitychange}).
    public void setLifecycleState(AppLifecycleState next) {
        Objects.requireNonNull(next, "next");
        if (closed && next != AppLifecycleState.STOPPING) return;
        state.set(next);
    }

    /// Returns the reactive effect scope bound to this lifetime.
    @Override
    public EffectScope scope() {
        return scope;
    }

    /// Returns the reactive lifecycle state of this single view.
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

    /// Sets or replaces the root view using a declarative {@link WidgetSpec}.
    public void setRoot(WidgetSpec spec) {
        Objects.requireNonNull(spec, "spec");
        setRoot(_ -> spec.materialize());
    }

    /// Sets or replaces the root view using a factory invoked with the active {@link AppContext}.
    public void setRoot(Function<AppContext, Widget> builder) {
        Objects.requireNonNull(builder, "builder");
        pendingRootBuilder = builder;
        @Nullable ManagedWindow primary = windowManager.primaryWindow();
        if (primary != null && primary.isOpen() && context != null) {
            Widget widget = Objects.requireNonNull(builder.apply(context), "root widget");
            mountedRoot = widget;
            primary.session().mount(widget, windowManager.baseEnvironment());
        }
    }

    /// Returns the pending root builder registered via {@link #setRoot}, or {@code null} if none was supplied.
    @Nullable Function<AppContext, Widget> pendingRootBuilder() {
        return pendingRootBuilder;
    }

    /// Records the mounted root widget produced during initial session startup.
    void recordMountedRoot(@Nullable Widget root) {
        this.mountedRoot = root;
    }

    /// Returns the currently mounted root widget, or {@code null} before mounting.
    public @Nullable Widget root() {
        @Nullable ManagedWindow primary = windowManager.primaryWindow();
        if (primary != null && primary.isOpen() && primary.runtime().root() != null) {
            return primary.runtime().root();
        }
        return mountedRoot;
    }

    /// Requests finishing this single-view application.
    /// Consults any shutdown veto listeners registered on the backing {@link WindowManager}.
    public boolean requestFinish() {
        if (closed) return true;
        AppLifecycleState prevState = state.peek();
        state.set(AppLifecycleState.STOPPING);
        boolean allowed = windowManager.requestShutdown(ShutdownReason.EXPLICIT_REQUEST);
        if (!allowed) {
            state.set(prevState);
            return false;
        }
        host.eventLoop().requestExit();
        return true;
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
