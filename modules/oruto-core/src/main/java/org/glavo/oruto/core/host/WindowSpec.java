package org.glavo.oruto.core.host;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.WindowSizeConstraints;
import org.glavo.oruto.spi.surface.WindowState;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowModality;
import org.glavo.oruto.spi.host.WindowRole;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Fluent specification describing a top-level window opened through {@link WindowManager}.
@NotNullByDefault
public final class WindowSpec {
    /// Native window creation descriptor.
    private final WindowDescriptor descriptor;
    /// Factory constructing the window's root widget with access to its managed handle.
    private final Function<ManagedWindow, Widget> rootBuilder;
    /// Optional singleton lookup key.
    private @Nullable String key;
    /// Explicit primary role, or null to default to true when no primary window is open.
    private @Nullable Boolean primary;
    /// Optional owning window whose closure cascades to this window.
    private @Nullable ManagedWindow owner;
    /// Optional environment overrides layered above the manager's base environment.
    private @Nullable Environment environment;
    /// Viewport clear color applied before mounting.
    private Color background = Color.WHITE;
    /// Optional externally managed presenter override.
    private @Nullable SurfacePresenter presenter;
    /// Whether this window closes an explicitly supplied presenter on teardown.
    private boolean ownsPresenter;
    /// Optional per-window presenter factory override.
    private @Nullable Function<WindowSurface, SurfacePresenter> presenterFactory;
    /// Optional per-window render threading mode override.
    private @Nullable RenderThreadingMode mode;
    /// Explicit scheduling override.
    private @Nullable RenderExecutor executor;
    /// Optional veto guard consulted before closing from a user close request.
    private @Nullable BooleanSupplier closeGuard;
    /// Optional setup hook invoked after creating the session and before mounting the root widget.
    private @Nullable Consumer<ManagedWindow> createdHook;

    /// Initializes the required descriptor and root builder.
    private WindowSpec(WindowDescriptor descriptor, Function<ManagedWindow, Widget> rootBuilder) {
        this.descriptor = Objects.requireNonNull(descriptor);
        this.rootBuilder = Objects.requireNonNull(rootBuilder);
    }

    /// Creates a specification whose root builder receives the newly created {@link ManagedWindow}.
    public static WindowSpec of(WindowDescriptor descriptor, Function<ManagedWindow, Widget> rootBuilder) {
        return new WindowSpec(descriptor, rootBuilder);
    }

    /// Creates a specification with a root widget supplier.
    public static WindowSpec of(WindowDescriptor descriptor, Supplier<Widget> rootSupplier) {
        Objects.requireNonNull(rootSupplier);
        return new WindowSpec(descriptor, window -> rootSupplier.get());
    }

    /// Assigns an optional logical singleton key.
    public WindowSpec key(@Nullable String key) {
        if (key != null && key.isBlank()) throw new IllegalArgumentException("Window key must not be blank");
        this.key = key;
        return this;
    }

    /// Marks whether this window acts as the primary window.
    public WindowSpec primary(boolean primary) {
        this.primary = primary;
        return this;
    }

    /// Assigns an optional owning window whose closure cascades to this window.
    public WindowSpec owner(@Nullable ManagedWindow owner) {
        this.owner = owner;
        return this;
    }

    /// Sets environment overrides layered on top of the manager's base environment.
    public WindowSpec environment(@Nullable Environment environment) {
        this.environment = environment;
        return this;
    }

    /// Sets the clear color applied before mounting the root widget.
    public WindowSpec background(Color color) {
        this.background = Objects.requireNonNull(color);
        return this;
    }

    /// Uses a caller-owned presenter without closing it when the window closes.
    public WindowSpec presenter(@Nullable SurfacePresenter presenter) {
        return presenter(presenter, false);
    }

    /// Uses the supplied presenter override, optionally transferring close ownership to the window.
    public WindowSpec presenter(@Nullable SurfacePresenter presenter, boolean ownsPresenter) {
        this.presenter = presenter;
        this.ownsPresenter = presenter != null && ownsPresenter;
        if (presenter != null) this.presenterFactory = null;
        return this;
    }

    /// Uses a per-window presenter factory whose created presenter is owned and closed with the window.
    public WindowSpec presenterFactory(@Nullable Function<WindowSurface, SurfacePresenter> factory) {
        this.presenterFactory = factory;
        if (factory != null) {
            this.presenter = null;
            this.ownsPresenter = false;
        }
        return this;
    }

    /// Overrides the threading mode for this window and its popups.
    public WindowSpec renderExecutor(@Nullable RenderExecutor executor) {
        this.executor = executor;
        return this;
    }

    /// Overrides the manager's default render threading mode for this window.
    public WindowSpec renderThreadingMode(@Nullable RenderThreadingMode mode) {
        this.mode = mode;
        return this;
    }

    /// Installs an optional veto guard consulted by {@link ManagedWindow#requestClose()}.
    public WindowSpec onCloseRequest(@Nullable BooleanSupplier guard) {
        this.closeGuard = guard;
        return this;
    }

    /// Installs a hook invoked after session creation and right before mounting the root widget.
    public WindowSpec onWindowCreated(@Nullable Consumer<ManagedWindow> setup) {
        this.createdHook = setup;
        return this;
    }

    /// Returns the executor override, if any.
    public @Nullable RenderExecutor renderExecutor() { return executor; }

    /// Window creation descriptor.
    public WindowDescriptor descriptor() { return descriptor; }
    /// Root widget builder.
    public Function<ManagedWindow, Widget> rootBuilder() { return rootBuilder; }
    /// Optional singleton key.
    public @Nullable String key() { return key; }
    /// Explicit primary preference, or null when automatic.
    @Nullable Boolean primaryPreference() { return primary; }
    /// Optional owning window.
    public @Nullable ManagedWindow owner() { return owner; }
    /// Optional per-window environment overrides.
    public @Nullable Environment environment() { return environment; }
    /// Configured viewport clear color.
    public Color background() { return background; }
    /// Optional explicit presenter override.
    public @Nullable SurfacePresenter presenter() { return presenter; }
    /// Whether an explicit presenter should be closed on window teardown.
    boolean ownsPresenter() { return ownsPresenter; }
    /// Optional per-window presenter factory override.
    public @Nullable Function<WindowSurface, SurfacePresenter> presenterFactory() { return presenterFactory; }
    /// Optional render threading mode override.
    public @Nullable RenderThreadingMode renderThreadingMode() { return mode; }
    /// Optional close veto guard.
    @Nullable BooleanSupplier closeGuard() { return closeGuard; }
    /// Optional pre-mount setup hook.
    @Nullable Consumer<ManagedWindow> createdHook() { return createdHook; }

    /// State to request when opening.
    private WindowState initialState = WindowState.NORMAL;
    /// Logical client bounds.
    private WindowSizeConstraints constraints = WindowSizeConstraints.UNCONSTRAINED;
    /// Semantic window role hinting native chrome and taskbar presence.
    private WindowRole role = WindowRole.NORMAL;
    /// Modality blocking scope coordinated by {@link WindowManager}.
    private WindowModality modality = WindowModality.NONE;

    /// Initial state request.
    public WindowState initialState() { return initialState; }
    /// Requests an initial presentation state.
    public WindowSpec initialState(WindowState value) { initialState = Objects.requireNonNull(value); return this; }
    /// Initial client bounds.
    public WindowSizeConstraints sizeConstraints() { return constraints; }
    /// Sets both bounds.
    public WindowSpec sizeConstraints(WindowSizeConstraints value) {
        constraints = Objects.requireNonNull(value);
        return this;
    }
    /// Changes or clears the lower bound.
    public WindowSpec minSize(@Nullable Size value) {
        return sizeConstraints(new WindowSizeConstraints(value, constraints.maxLogicalSize()));
    }
    /// Changes or clears the upper bound.
    public WindowSpec maxSize(@Nullable Size value) {
        return sizeConstraints(new WindowSizeConstraints(constraints.minLogicalSize(), value));
    }
    /// Semantic window role applied on creation.
    public WindowRole role() { return role; }
    /// Sets the semantic window role hinting OS chrome, taskbar entry, and floating behavior.
    public WindowSpec role(WindowRole value) {
        role = Objects.requireNonNull(value);
        return this;
    }
    /// Modality scope enforced by {@link WindowManager}.
    public WindowModality modality() { return modality; }
    /// Sets the modality scope for this window. {@link WindowModality#WINDOW_MODAL} requires an {@link #owner(ManagedWindow)}.
    public WindowSpec modality(WindowModality value) {
        modality = Objects.requireNonNull(value);
        return this;
    }
}
