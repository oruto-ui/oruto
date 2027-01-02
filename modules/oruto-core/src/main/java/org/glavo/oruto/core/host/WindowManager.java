package org.glavo.oruto.core.host;

import org.glavo.oruto.spi.surface.WindowState;
import org.glavo.oruto.spi.surface.WindowSizeConstraints;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowModality;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.AttentionUrgency;
import org.glavo.oruto.spi.surface.WindowModalityCapability;
import org.glavo.oruto.spi.surface.WindowStateCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Coordinates multiple top-level windows sharing a {@link PlatformHost}, resource tracker, and base environment.
@NotNullByDefault
public final class WindowManager implements AutoCloseable {
    /// Environment binding exposing the owning manager to widgets inside managed windows.
    public static final EnvironmentKey<@Nullable WindowManager> CURRENT = EnvironmentKey.of(() -> null);

    /// Host owning window creation and the platform event loop.
    private final PlatformHost host;
    /// Shared resource tracker surviving individual secondary window closures.
    private final ResourceLifecycleTracker tracker;
    /// Default presenter factory applied when a {@link WindowSpec} specifies no override.
    private final Function<WindowSurface, SurfacePresenter> presenterFactory;
    /// Default render threading policy applied when a {@link WindowSpec} specifies no override.
    private RenderExecutor defaultExecutor;
    /// Live managed windows in creation order.
    private final List<ManagedWindow> liveWindows = new ArrayList<>();
    /// Live modal windows in opening order (stack for deterministic nested unwind).
    private final List<ManagedWindow> activeModals = new ArrayList<>();
    /// Singleton window index keyed by {@link WindowSpec#key()}.
    private final Map<String, ManagedWindow> byKey = new LinkedHashMap<>();
    /// Reactive snapshot of currently open managed windows.
    private final Signal<@Unmodifiable List<ManagedWindow>> windowsSignal = Signal.of(List.of());
    /// Reactive pointer to the currently focused managed window, if any.
    private final Signal<@Nullable ManagedWindow> focusedSignal = Signal.of(null);
    /// Shared logical environment inherited by newly opened windows.
    private Environment baseEnvironment = Environment.empty();
    /// Default driver policy for subsequent windows.
    private ControllerSelectionPolicy controllerPolicy = ControllerSelectionPolicy.automatic();
    /// Exit policy evaluated as managed windows close.
    private WindowClosePolicy closePolicy = WindowClosePolicy.EXIT_WHEN_LAST_CLOSED;
    /// Shutdown veto listeners consulted before closing remaining windows and exiting the event loop.
    private final List<Consumer<ShutdownRequest>> shutdownListeners = new ArrayList<>();
    /// Current primary window, if open.
    private @Nullable ManagedWindow primaryWindow;
    /// Monotonic identifier counter for managed windows.
    private long nextId;
    /// Guards against recursive exit evaluation while closing remaining windows.
    private boolean closingAll;
    /// Guards against reentrant shutdown requests.
    private boolean shuttingDown;
    /// Prevents evaluating exit policy during a failing window creation rollback.
    private int openingDepth;
    /// Prevents opening new windows after shutdown starts.
    private boolean closed;

    /// Creates a manager coordinating top-level windows on the supplied platform host.
    public WindowManager(PlatformHost host, ResourceLifecycleTracker tracker,
                         Function<WindowSurface, SurfacePresenter> presenterFactory,
                         RenderThreadingMode defaultMode) {
        this(host, tracker, presenterFactory, RenderExecutor.fromMode(defaultMode));
    }

    /// Creates a manager borrowing the specified executor for new windows.
    public WindowManager(PlatformHost host, ResourceLifecycleTracker tracker,
                         Function<WindowSurface, SurfacePresenter> presenterFactory,
                         RenderExecutor executor) {
        this.host = Objects.requireNonNull(host);
        this.tracker = Objects.requireNonNull(tracker);
        this.presenterFactory = Objects.requireNonNull(presenterFactory);
        defaultExecutor = Objects.requireNonNull(executor);
    }

    /// Changes the default executor for subsequently opened windows.
    public WindowManager renderExecutor(RenderExecutor executor) {
        defaultExecutor = Objects.requireNonNull(executor);
        return this;
    }

    /// Selects controller input for windows opened after this call and their popups.
    public WindowManager controllerPolicy(ControllerSelectionPolicy policy) {
        controllerPolicy = Objects.requireNonNull(policy);
        return this;
    }

    /// Configures the exit policy applied when managed windows close.
    public WindowManager closePolicy(WindowClosePolicy policy) {
        this.closePolicy = Objects.requireNonNull(policy);
        return this;
    }

    /// Returns the active exit policy applied when managed windows close.
    public WindowClosePolicy closePolicy() {
        return closePolicy;
    }

    /// Subscribes a listener consulted before shutting down the application.
    /// Any listener calling {@link ShutdownRequest#cancel()} vetoes shutdown cleanly.
    public Subscription onShutdownRequested(Consumer<ShutdownRequest> listener) {
        Objects.requireNonNull(listener, "listener");
        shutdownListeners.add(listener);
        return () -> shutdownListeners.remove(listener);
    }

    /// Requests graceful shutdown for the specified {@code reason}.
    /// Consults {@link #onShutdownRequested} listeners; returns {@code false} if vetoed.
    public boolean requestShutdown(ShutdownReason reason) {
        Objects.requireNonNull(reason, "reason");
        if (closed) return true;
        if (shuttingDown) return true;
        var request = new ShutdownRequest(reason);
        for (var listener : List.copyOf(shutdownListeners)) {
            listener.accept(request);
        }
        if (request.isCancelled()) return false;
        shuttingDown = true;
        try {
            closeRemaining();
            host.eventLoop().requestExit();
            return true;
        } finally {
            shuttingDown = false;
        }
    }

    /// Reassigns the primary window role to an open window managed by this manager.
    public void setPrimaryWindow(ManagedWindow window) {
        Objects.requireNonNull(window, "window");
        if (closed) throw new IllegalStateException("WindowManager is closed");
        if (!window.isOpen() || !liveWindows.contains(window)) {
            throw new IllegalArgumentException("Window must be open and managed by this WindowManager");
        }
        if (primaryWindow == window) return;
        if (primaryWindow != null) primaryWindow.setPrimary(false);
        primaryWindow = window;
        window.setPrimary(true);
    }

    /// Replaces the shared base environment inherited by subsequently opened windows.
    public WindowManager baseEnvironment(Environment environment) {
        this.baseEnvironment = Objects.requireNonNull(environment);
        return this;
    }

    /// Returns the current shared base environment.
    public Environment baseEnvironment() {
        return baseEnvironment;
    }

    /// Updates the shared base environment and propagates changes to every open managed window.
    public void updateBaseEnvironment(UnaryOperator<Environment> updater) {
        Objects.requireNonNull(updater);
        Environment next = Objects.requireNonNull(updater.apply(baseEnvironment));
        baseEnvironment = next;
        for (var window : List.copyOf(liveWindows)) {
            if (!window.isOpen()) continue;
            window.session().updateBaseEnvironment(window.resolvedEnvironment(next));
        }
    }

    /// Opens a new top-level window described by {@code spec}.
    /// Throws {@link IllegalStateException} when a live window already occupies {@code spec.key()}.
    public ManagedWindow open(WindowSpec spec) {
        return open(spec, null);
    }

    /// Adopts an external surface with the same mounting and rollback rules as a new window.
    public ManagedWindow adopt(WindowSurface surface, WindowSpec spec) {
        return open(spec, Objects.requireNonNull(surface));
    }

    /// Validates the specification before taking ownership of the surface.
    private ManagedWindow open(WindowSpec spec, @Nullable WindowSurface existing) {
        Objects.requireNonNull(spec);
        if (closed) throw new IllegalStateException("WindowManager is closed");
        @Nullable String key = spec.key();
        if (key != null && byKey.containsKey(key)) {
            throw new IllegalStateException("Window already open for key: " + key);
        }
        @Nullable ManagedWindow owner = spec.owner();
        if (spec.modality() == WindowModality.WINDOW_MODAL && owner == null) {
            throw new IllegalArgumentException("WINDOW_MODAL requires an owner window");
        }
        if (owner != null && (!owner.isOpen() || !liveWindows.contains(owner))) {
            throw new IllegalArgumentException("Owner window must be open and managed by this WindowManager");
        }
        @Nullable Boolean primaryPref = spec.primaryPreference();
        boolean isPrimary = primaryPref != null ? primaryPref : (primaryWindow == null);
        if (isPrimary && primaryWindow != null && primaryWindow.isOpen()) {
            throw new IllegalStateException("Primary window is already open");
        }

        WindowDescriptor effectiveDescriptor = spec.descriptor()
                .withRole(spec.role())
                .withModality(spec.modality())
                .withOwnerSurface(owner == null ? null : owner.surface());

        WindowSurface surface = existing != null ? existing : host.createWindow(effectiveDescriptor);
        SurfacePresenter presenter;
        boolean ownsPresenter;
        @Nullable SurfacePresenter explicitPresenter = spec.presenter();
        @Nullable var factory = spec.presenterFactory();
        try {
            if (explicitPresenter != null) {
                presenter = explicitPresenter;
                ownsPresenter = spec.ownsPresenter();
            } else if (factory != null) {
                presenter = Objects.requireNonNull(factory.apply(surface));
                ownsPresenter = true;
            } else {
                presenter = Objects.requireNonNull(presenterFactory.apply(surface));
                ownsPresenter = true;
            }
        } catch (RuntimeException | Error ex) {
            try (surface) {
                throw ex;
            }
        }

        @Nullable var executor = spec.renderExecutor();
        if (executor == null) {
            @Nullable var mode = spec.renderThreadingMode();
            executor = mode == null ? defaultExecutor : RenderExecutor.fromMode(mode);
        }
        var runtime = new UIRuntime();
        WindowHostSession session;
        try {
            session = new WindowHostSession(host, surface, runtime, presenter, tracker, executor, controllerPolicy);
        } catch (RuntimeException | Error ex) {
            try {
                try (surface) {
                    runtime.close();
                }
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != ex) ex.addSuppressed(cleanup);
            } finally {
                if (ownsPresenter && presenter instanceof AutoCloseable closeable) {
                    try {
                        closeable.close();
                    } catch (Exception cleanup) {
                        if (cleanup != ex) ex.addSuppressed(cleanup);
                    }
                }
            }
            throw ex;
        }

        return registerManaged(key, isPrimary, owner, effectiveDescriptor, surface, session, presenter,
                ownsPresenter, spec.environment(), spec.closeGuard(), spec.background(), managed -> {
                    if (!spec.sizeConstraints().equals(WindowSizeConstraints.UNCONSTRAINED)) {
                        managed.setSizeConstraints(spec.sizeConstraints());
                    }
                    if (spec.initialState() != WindowState.NORMAL) {
                        managed.setWindowState(spec.initialState());
                    }
                    if (spec.createdHook() != null) spec.createdHook().accept(managed);
                },
                spec.rootBuilder());
    }

    /// Registers an already-constructed primary or custom window session with this manager.
    public ManagedWindow adopt(@Nullable String key, boolean isPrimary, WindowDescriptor descriptor,
                               WindowSurface surface, WindowHostSession session, SurfacePresenter presenter,
                               boolean ownsPresenter, @Nullable Environment environmentOverrides) {
        if (closed) throw new IllegalStateException("WindowManager is closed");
        if (key != null && byKey.containsKey(key)) {
            throw new IllegalStateException("Window already open for key: " + key);
        }
        if (isPrimary && primaryWindow != null && primaryWindow.isOpen()) {
            throw new IllegalStateException("Primary window is already open");
        }
        var managed = new ManagedWindow(this, ++nextId, key, isPrimary, null, descriptor,
                surface, session, presenter, ownsPresenter, environmentOverrides, null);
        attachManaged(managed, session);
        return managed;
    }

    /// Attaches tracking and lifecycle listeners for a newly created or adopted window.
    private void attachManaged(ManagedWindow managed, WindowHostSession session) {
        @Nullable ManagedWindow previousPrimary = primaryWindow;
        @Nullable ManagedWindow previousFocused = focusedSignal.peek();
        @Nullable java.util.function.Consumer<Boolean> focusListener = null;
        @Nullable Runnable closeListener = null;
        boolean addedLive = false;
        boolean addedKey = false;
        boolean addedChild = false;
        boolean addedModal = false;
        boolean closeHandlerSet = false;
        try {
            focusListener = focused -> handleFocusChanged(managed, focused);
            closeListener = () -> handleWindowClosed(managed);
            session.setCloseHandler(managed::requestClose);
            closeHandlerSet = true;
            session.addFocusListener(focusListener);
            session.addCloseListener(closeListener);
            liveWindows.add(managed);
            addedLive = true;
            if (managed.key() != null) {
                byKey.put(managed.key(), managed);
                addedKey = true;
            }
            if (managed.isPrimary()) primaryWindow = managed;
            if (managed.owner() != null) {
                managed.owner().addOwnedChild(managed);
                addedChild = true;
            }
            if (managed.modality() != WindowModality.NONE) {
                activeModals.add(managed);
                addedModal = true;
                recomputeModality();
            }
            publishWindows();
            if (session.isWindowFocused()) focusedSignal.set(managed);
        } catch (RuntimeException | Error ex) {
            if (addedModal) {
                activeModals.remove(managed);
                recomputeModality();
            }
            if (addedChild && managed.owner() != null) managed.owner().removeOwnedChild(managed);
            if (addedKey && managed.key() != null) byKey.remove(managed.key(), managed);
            if (managed.isPrimary()) primaryWindow = previousPrimary;
            if (addedLive) {
                liveWindows.remove(managed);
                publishWindows();
            }
            if (focusedSignal.peek() != previousFocused) focusedSignal.set(previousFocused);
            if (closeListener != null) session.removeCloseListener(closeListener);
            if (focusListener != null) session.removeFocusListener(focusListener);
            if (closeHandlerSet) session.setCloseHandler(session::close);
            throw ex;
        }
    }

    /// Finishes initialization and mounting for a window opened through {@link #open(WindowSpec)}.
    private ManagedWindow registerManaged(@Nullable String key, boolean isPrimary, @Nullable ManagedWindow owner,
                                          WindowDescriptor descriptor, WindowSurface surface,
                                          WindowHostSession session, SurfacePresenter presenter,
                                          boolean ownsPresenter, @Nullable Environment environmentOverrides,
                                          @Nullable java.util.function.BooleanSupplier closeGuard,
                                          org.glavo.oruto.base.color.Color background,
                                          @Nullable java.util.function.Consumer<ManagedWindow> createdHook,
                                          Function<ManagedWindow, org.glavo.oruto.core.component.Widget> rootBuilder) {
        var managed = new ManagedWindow(this, ++nextId, key, isPrimary, owner, descriptor,
                surface, session, presenter, ownsPresenter, environmentOverrides, closeGuard);
        attachManaged(managed, session);
        openingDepth++;
        try {
            session.setBackgroundColor(background);
            if (createdHook != null) createdHook.accept(managed);
            var root = Objects.requireNonNull(rootBuilder.apply(managed));
            session.mount(root, managed.resolvedEnvironment(baseEnvironment));
            return managed;
        } catch (RuntimeException | Error ex) {
            try {
                managed.close();
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != ex) ex.addSuppressed(cleanup);
            }
            throw ex;
        } finally {
            openingDepth--;
        }
    }

    /// Returns the existing open window for {@code key}, or opens a new window keyed by {@code key}.
    public ManagedWindow openOrGet(String key, Supplier<WindowSpec> specSupplier) {
        Objects.requireNonNull(key);
        Objects.requireNonNull(specSupplier);
        @Nullable ManagedWindow existing = byKey.get(key);
        if (existing != null && existing.isOpen()) {
            existing.surface().setVisible(true);
            existing.surface().requestWakeup();
            return existing;
        }
        WindowSpec spec = Objects.requireNonNull(specSupplier.get());
        if (spec.key() == null) spec.key(key);
        else if (!key.equals(spec.key())) {
            throw new IllegalArgumentException("Spec key '" + spec.key() + "' does not match requested key '" + key + "'");
        }
        return open(spec);
    }

    /// Looks up an open managed window by its logical singleton key.
    public @Nullable ManagedWindow findWindow(String key) {
        @Nullable ManagedWindow window = byKey.get(Objects.requireNonNull(key));
        return window != null && window.isOpen() ? window : null;
    }

    /// Returns the currently open primary window, or null if none is active.
    public @Nullable ManagedWindow primaryWindow() {
        return primaryWindow != null && primaryWindow.isOpen() ? primaryWindow : null;
    }

    /// Reactive immutable snapshot of all open managed windows in creation order.
    public ReadableSignal<@Unmodifiable List<ManagedWindow>> windows() {
        return windowsSignal;
    }

    /// Reactive signal pointing to the currently focused managed window, if any.
    public ReadableSignal<@Nullable ManagedWindow> focusedWindow() {
        return focusedSignal;
    }

    /// Returns the current number of open managed windows.
    public int windowCount() {
        return liveWindows.size();
    }

    /// Reports whether the underlying platform host supports opening multiple independent top-level windows.
    public boolean supportsMultipleWindows() {
        return !"web".equals(host.name());
    }

    /// Publishes an immutable list snapshot to {@link #windows()}.
    private void publishWindows() {
        windowsSignal.set(List.copyOf(liveWindows));
    }

    /// Synchronizes per-window and manager-level focus signals.
    private void handleFocusChanged(ManagedWindow window, boolean focused) {
        window.setFocused(focused);
        if (focused) {
            focusedSignal.set(window);
        } else if (focusedSignal.peek() == window) {
            focusedSignal.set(null);
        }
    }

    /// Reports whether input to {@code window} is currently blocked by any open modal window.
    public boolean isBlocked(ManagedWindow window) {
        return blockingModal(window) != null;
    }

    /// Returns the newest open modal window currently blocking {@code window}, or null if interactive.
    public @Nullable ManagedWindow blockingModal(ManagedWindow window) {
        Objects.requireNonNull(window, "window");
        for (int i = activeModals.size() - 1; i >= 0; i--) {
            var modal = activeModals.get(i);
            if (!modal.isOpen()) continue;
            if (window == modal || isOwnedDescendant(window, modal)) continue;
            if (modal.modality() == WindowModality.APPLICATION_MODAL) return modal;
            @Nullable ManagedWindow owner = modal.owner();
            if (modal.modality() == WindowModality.WINDOW_MODAL && owner != null) {
                if (window == owner || isOwnedDescendant(window, owner) || isOwnedDescendant(owner, window)) {
                    return modal;
                }
            }
        }
        return null;
    }

    /// Returns true when {@code candidate} descends from {@code ancestor} through {@link ManagedWindow#owner()}.
    private static boolean isOwnedDescendant(ManagedWindow candidate, ManagedWindow ancestor) {
        @Nullable ManagedWindow current = candidate.owner();
        while (current != null) {
            if (current == ancestor) return true;
            current = current.owner();
        }
        return false;
    }

    /// Recomputes authoritative blocked status for every live window without prematurely unblocking nested owners.
    private void recomputeModality() {
        for (var window : List.copyOf(liveWindows)) {
            if (!window.isOpen()) continue;
            @Nullable ManagedWindow blocker = blockingModal(window);
            boolean shouldBlock = blocker != null;
            @Nullable Runnable attention = blocker == null ? null : () -> requestModalAttention(blocker);
            window.session().setModalBlocked(shouldBlock, attention);
            if (window.updateModalBlocked(shouldBlock)) {
                @Nullable var cap = window.surface().queryCapability(WindowModalityCapability.class);
                if (cap != null) cap.setNativeInputBlocked(shouldBlock);
            }
        }
    }

    /// Raises or flashes the active modal window when the user interacts with a blocked window.
    private static void requestModalAttention(ManagedWindow modal) {
        if (!modal.isOpen()) return;
        @Nullable var cap = modal.surface().queryCapability(WindowModalityCapability.class);
        if (cap != null) {
            cap.requestAttention();
        } else {
            @Nullable var state = modal.surface().queryCapability(WindowStateCapability.class);
            if (state != null) state.requestAttention(AttentionUrgency.INFORMATIONAL);
        }
        modal.surface().requestWakeup();
    }

    /// Removes a closed window, releases its owned presenter, and evaluates the configured close policy.
    private void handleWindowClosed(ManagedWindow window) {
        boolean removed = liveWindows.remove(window);
        boolean wasModal = activeModals.remove(window);
        if (window.key() != null) byKey.remove(window.key(), window);
        boolean wasPrimary = window == primaryWindow;
        if (wasPrimary) primaryWindow = null;
        if (focusedSignal.peek() == window) focusedSignal.set(null);
        if (wasModal) {
            recomputeModality();
            @Nullable ManagedWindow owner = window.owner();
            if (owner != null && owner.isOpen() && !isBlocked(owner)) {
                owner.session().restoreFocusAfterModal();
            }
        }
        if (removed) publishWindows();
        try {
            window.markClosedAndReleasePresenter();
        } finally {
            if (!closingAll && !closed && !shuttingDown && openingDepth == 0) {
                switch (closePolicy) {
                    case EXIT_WHEN_LAST_CLOSED -> {
                        if (liveWindows.isEmpty()) requestShutdown(ShutdownReason.LAST_WINDOW_CLOSED);
                    }
                    case EXIT_WHEN_PRIMARY_CLOSED -> {
                        if (wasPrimary) requestShutdown(ShutdownReason.PRIMARY_WINDOW_CLOSED);
                    }
                    case MANUAL -> {}
                    case PLATFORM_DEFAULT -> {
                        if (liveWindows.isEmpty()) {
                            @Nullable var cap = host.queryCapability(org.glavo.oruto.spi.host.PlatformBehaviorCapability.class);
                            var behavior = cap != null ? cap.currentBehavior() : org.glavo.oruto.spi.host.PlatformBehavior.current();
                            if (behavior.quitOnLastWindowClosed()) {
                                requestShutdown(ShutdownReason.LAST_WINDOW_CLOSED);
                            }
                        }
                    }
                }
            }
        }
    }

    /// Closes all remaining open windows, collecting suppressed failures so every window cleans up.
    private void closeRemaining() {
        boolean prev = closingAll;
        closingAll = true;
        @Nullable Throwable failure = null;
        try {
            for (var window : List.copyOf(liveWindows).reversed()) {
                try {
                    window.close();
                } catch (RuntimeException | Error ex) {
                    if (failure == null) failure = ex;
                    else if (failure != ex) failure.addSuppressed(ex);
                }
            }
        } finally {
            closingAll = prev;
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Closes all remaining managed windows safely and clears manager indices.
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            closeRemaining();
        } finally {
            activeModals.clear();
            liveWindows.clear();
            byKey.clear();
            primaryWindow = null;
            focusedSignal.set(null);
            publishWindows();
        }
    }
}
