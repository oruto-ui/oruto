package org.glavo.oruto.core.host;

import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowModality;
import org.glavo.oruto.spi.host.WindowRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Handle representing one top-level window coordinated by {@link WindowManager}.
@NotNullByDefault
public final class ManagedWindow implements AutoCloseable {
    /// Owning manager coordinating lifecycle and shared environment updates.
    private final WindowManager manager;
    /// Unique monotonic window identifier within the owning manager.
    private final long id;
    /// Optional singleton lookup key.
    private final @Nullable String key;
    /// Whether this window holds the primary role.
    private boolean primary;
    /// Optional owning window whose closure cascades to this window.
    private final @Nullable ManagedWindow owner;
    /// Original window descriptor.
    private final WindowDescriptor descriptor;
    /// Underlying platform window surface.
    private final WindowSurface surface;
    /// Host session driving this window's commits and events.
    private final WindowHostSession session;
    /// Presenter bound to this window's session.
    private final SurfacePresenter presenter;
    /// Whether closing this window should also close its presenter after draining.
    private final boolean ownsPresenter;
    /// Optional per-window environment overrides re-applied during base updates.
    private final @Nullable Environment environmentOverrides;
    /// Reactive OS focus flag for this window.
    private final BooleanSignal focused;
    /// Child windows owned directly by this window.
    private final List<ManagedWindow> ownedChildren = new ArrayList<>();
    /// Optional veto guard consulted by {@link #requestClose()}.
    private BooleanSupplier closeGuard;
    /// Prevents duplicate close cascades and tracks open status.
    private boolean closing;
    /// Flipped to true once teardown finishes.
    private boolean closed;
    /// Last native input-blocked state pushed to {@link WindowModalityCapability}.
    private boolean modalBlocked;
    /// Completed once teardown finishes so callers can await modal dismissal asynchronously.
    private final CompletableFuture<Void> closedFuture = new CompletableFuture<>();

    /// Constructs a managed window registered with the supplied manager.
    ManagedWindow(WindowManager manager, long id, @Nullable String key, boolean primary,
                  @Nullable ManagedWindow owner, WindowDescriptor descriptor, WindowSurface surface,
                  WindowHostSession session, SurfacePresenter presenter, boolean ownsPresenter,
                  @Nullable Environment environmentOverrides, @Nullable BooleanSupplier closeGuard) {
        this.manager = manager;
        this.id = id;
        this.key = key;
        this.primary = primary;
        this.owner = owner;
        this.descriptor = descriptor;
        this.surface = surface;
        this.session = session;
        this.presenter = presenter;
        this.ownsPresenter = ownsPresenter;
        this.environmentOverrides = environmentOverrides;
        stateControl = surface.queryCapability(WindowStateCapability.class);
        state = Signal.of(stateControl == null ? WindowState.NORMAL : stateControl.windowState());
        if (stateControl != null) stateControl.setStateListener(this::stateChanged);
        this.focused = Signal.ofBoolean(session.isWindowFocused());
        this.closeGuard = closeGuard == null ? () -> true : closeGuard;
    }

    /// Unique monotonic identifier assigned by the owning {@link WindowManager}.
    public long id() { return id; }

    /// Optional logical singleton key, or null for anonymous windows.
    public @Nullable String key() { return key; }

    /// Whether this window is designated as the primary window.
    public boolean isPrimary() { return primary; }

    /// Updates whether this window holds the primary role.
    void setPrimary(boolean primary) { this.primary = primary; }

    /// Optional owning window whose closure cascades to this window.
    public @Nullable ManagedWindow owner() { return owner; }

    /// Descriptor used to create this window.
    public WindowDescriptor descriptor() { return descriptor; }

    /// Semantic role assigned to this window.
    public WindowRole role() { return descriptor.role(); }

    /// Modality scope assigned to this window.
    public WindowModality modality() { return descriptor.modality(); }

    /// Completion stage resolved asynchronously once this window finishes closing.
    public CompletionStage<Void> whenClosed() { return closedFuture.minimalCompletionStage(); }

    /// Whether input to this window is currently blocked by an active modal window.
    public boolean isModalBlocked() { return modalBlocked; }

    /// Updates cached blocked state, returning true only when the flag actually changed.
    boolean updateModalBlocked(boolean blocked) {
        if (modalBlocked == blocked) return false;
        modalBlocked = blocked;
        return true;
    }

    /// Native or headless window surface.
    public WindowSurface surface() { return surface; }

    /// Host session owning this window's UI runtime and presenter pump.
    public WindowHostSession session() { return session; }

    /// Single-writer UI runtime bound to this window.
    public UIRuntime runtime() { return session.runtime(); }

    /// Whether this window has not finished closing.
    public boolean isOpen() { return !closed; }

    /// Reactive signal reflecting whether this window holds OS keyboard focus.
    public ReadableBooleanSignal focused() { return focused; }

    /// Reactive snapshot of connected local and mirror controllers observed by this window.
    public ReadableSignal<@org.jetbrains.annotations.Unmodifiable List<ControllerInfo>> connectedControllersSignal() {
        return session.connectedControllersSignal();
    }

    /// Returns the per-window registry binding device channels to declarative navigation groups.
    public org.glavo.oruto.core.focus.DeviceNavigationBindings navigationBindings() {
        return session.navigationBindings();
    }

    /// Installs or replaces the close-request veto guard consulted by {@link #requestClose()}.
    public ManagedWindow onCloseRequest(BooleanSupplier allowClose) {
        closeGuard = Objects.requireNonNull(allowClose);
        return this;
    }

    /// Consults the close veto guard and closes the window when allowed.
    public void requestClose() {
        if (closed || closing) return;
        if (closeGuard.getAsBoolean()) close();
    }

    /// Tracks a child window that must close before this owner finishes closing.
    void addOwnedChild(ManagedWindow child) {
        ownedChildren.add(child);
    }

    /// Detaches a child window after it closes.
    void removeOwnedChild(ManagedWindow child) {
        ownedChildren.remove(child);
    }

    /// Updates this window's reactive focus signal.
    void setFocused(boolean value) {
        if (focused.peek() != value) focused.set(value);
    }

    /// Returns the merged base-plus-override environment snapshot for this window.
    Environment resolvedEnvironment(Environment base) {
        Environment merged = environmentOverrides == null ? base : base.overlay(environmentOverrides);
        return merged.with(WindowManager.CURRENT, manager);
    }

    /// Marks teardown complete and closes an owned presenter after the session pump has drained.
    void markClosedAndReleasePresenter() {
        closed = true;
        if (stateControl != null) stateControl.setStateListener(null);
        focused.set(false);
        if (owner != null) owner.removeOwnedChild(this);
        try {
            if (ownsPresenter && presenter instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ex) {
                    throw ex instanceof RuntimeException runtime ? runtime : new IllegalStateException(ex);
                }
            }
        } finally {
            closedFuture.complete(null);
        }
    }

    /// Closes owned child windows first, then closes this window's session idempotently.
    @Override
    public void close() {
        if (closed || closing) return;
        closing = true;
        @Nullable Throwable failure = null;
        for (var child : List.copyOf(ownedChildren).reversed()) {
            try {
                child.close();
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        try {
            session.close();
        } catch (RuntimeException | Error ex) {
            if (failure == null) failure = ex;
            else if (failure != ex) failure.addSuppressed(ex);
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Optional platform controls.
    private final @Nullable WindowStateCapability stateControl;
    /// Last confirmed presentation mode.
    private final Signal<WindowState> state;
    /// Restore target when leaving fullscreen.
    private WindowState restore = WindowState.NORMAL;

    /// Remembers the last normal or maximized mode, including OS-driven transitions.
    private void stateChanged(WindowState value) {
        if (closed || state.peek() == value) return;
        if (value == WindowState.FULLSCREEN) {
            restore = state.peek() == WindowState.MAXIMIZED ? WindowState.MAXIMIZED : WindowState.NORMAL;
        }
        state.set(value);
    }

    /// Current confirmed presentation mode.
    public ReadableSignal<WindowState> windowState() { return state; }
    /// Requests a presentation mode if supported.
    public void setWindowState(WindowState value) {
        Objects.requireNonNull(value);
        if (!closed && stateControl != null) {
            stateControl.setWindowState(value);
            stateChanged(stateControl.windowState());
        }
    }
    /// Restores the previous maximized or normal state on exit.
    public void setFullscreen(boolean fullscreen) {
        if (fullscreen) setWindowState(WindowState.FULLSCREEN);
        else if (state.peek() == WindowState.FULLSCREEN) setWindowState(restore);
    }
    /// Current logical client bounds.
    public WindowSizeConstraints sizeConstraints() {
        return stateControl == null ? WindowSizeConstraints.UNCONSTRAINED : stateControl.sizeConstraints();
    }
    /// Changes logical client bounds.
    public void setSizeConstraints(WindowSizeConstraints value) {
        Objects.requireNonNull(value);
        if (!closed && stateControl != null) stateControl.setSizeConstraints(value);
    }
    /// Asks for attention without activating the window.
    public void requestAttention(AttentionUrgency urgency) {
        Objects.requireNonNull(urgency);
        if (!closed && stateControl != null) stateControl.requestAttention(urgency);
    }
    /// Cancels outstanding attention.
    public void cancelAttention() { if (!closed && stateControl != null) stateControl.cancelAttention(); }
    /// Whether relative mouse input is active.
    public boolean isPointerLocked() { return session.isPointerLocked(); }
    /// Requests or releases relative mouse input.
    public boolean setPointerLocked(boolean locked) { return session.setPointerLocked(locked); }
}
