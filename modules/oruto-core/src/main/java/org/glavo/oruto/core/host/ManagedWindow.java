package org.glavo.oruto.core.host;

import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Handle representing one top-level window coordinated by {@link WindowManager}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ManagedWindow implements AutoCloseable {
    /// Owning manager coordinating lifecycle and shared environment updates.
    private final WindowManager manager;
    /// Unique monotonic window identifier within the owning manager.
    private final long id;
    /// Optional singleton lookup key.
    private final @Nullable String key;
    /// Whether this window holds the primary role.
    private final boolean primary;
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
        this.focused = Signal.ofBoolean(session.isWindowFocused());
        this.closeGuard = closeGuard == null ? () -> true : closeGuard;
    }

    /// Unique monotonic identifier assigned by the owning {@link WindowManager}.
    public long id() { return id; }

    /// Optional logical singleton key, or null for anonymous windows.
    public @Nullable String key() { return key; }

    /// Whether this window is designated as the primary window.
    public boolean isPrimary() { return primary; }

    /// Optional owning window whose closure cascades to this window.
    public @Nullable ManagedWindow owner() { return owner; }

    /// Descriptor used to create this window.
    public WindowDescriptor descriptor() { return descriptor; }

    /// Native or headless window surface.
    public WindowSurface surface() { return surface; }

    /// Host session owning this window's UI runtime and presenter pump.
    public WindowHostSession session() { return session; }

    /// Single-writer UI runtime bound to this window.
    public UiRuntime runtime() { return session.runtime(); }

    /// Whether this window has not finished closing.
    public boolean isOpen() { return !closed; }

    /// Reactive signal reflecting whether this window holds OS keyboard focus.
    public ReadableBooleanSignal focused() { return focused; }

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
        focused.set(false);
        if (owner != null) owner.removeOwnedChild(this);
        if (ownsPresenter && presenter instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ex) {
                throw ex instanceof RuntimeException runtime ? runtime : new IllegalStateException(ex);
            }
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
}
