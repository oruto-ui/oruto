package org.glavo.oruto.platform.swing;

import org.glavo.oruto.platform.swing.internal.*;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.beans.PropertyChangeListener;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Explicit EDT attachment for embedding. This host never participates in platform discovery.
@NotNullByDefault
public final class SwingPlatformHost implements PlatformHost {
    /// Adapter for the current EDT.
    private final SwingEventLoop loop = new SwingEventLoop();
    /// System clipboard bridge.
    private final SwingClipboard clipboard = new SwingClipboard();
    /// Asynchronous shell actions.
    private final SwingDesktopLaunch desktop = new SwingDesktopLaunch();
    /// Monitor topology.
    private final SwingDisplays displays = new SwingDisplays();
    /// Monitors can change as an embedding window moves between devices.
    private final PropertyChangeListener graphics = event -> displays.refresh();
    /// Look-and-feel preferences shared by all panels.
    private final SwingAppearance appearance = new SwingAppearance();
    /// Toolkit interaction preferences shared by all panels.
    private final SwingInteractionHints interactionHints = new SwingInteractionHints();
    /// Panels awaiting retirement.
    private final Set<SwingWindowSurface> windows = new LinkedHashSet<>();
    /// Host-local surface sequence.
    private long sequence;
    /// Rejects new panels after detachment.
    private boolean closed;

    /// Attaches only after the caller's thread has been checked.
    private SwingPlatformHost() {}

    /// Attaches to the current Swing EDT without starting an event loop.
    public static SwingPlatformHost attach() {
        SwingEventLoop.check();
        return new SwingPlatformHost();
    }

    /// Stable embedding backend identifier.
    @Override public String name() { return "swing"; }
    /// The externally driven Swing event queue.
    @Override public HostEventLoop eventLoop() { return loop; }
    /// Monotonic clock for UI deadlines and rendering.
    @Override public long nanoTime() { return System.nanoTime(); }

    /// Creates a panel that can be retrieved with [#panel(WindowSurface)].
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        SwingEventLoop.check();
        if (closed) throw new IllegalStateException("Swing host closed");
        var window = new SwingWindowSurface(loop, () -> ++sequence, descriptor, SwingPanel::new, this::detach);
        window.panel().addPropertyChangeListener("graphicsConfiguration", graphics);
        windows.add(window);
        return window;
    }

    /// Releases the topology observer when a single panel is disposed.
    private void detach(SwingWindowSurface window) {
        window.panel().removePropertyChangeListener("graphicsConfiguration", graphics);
        windows.remove(window);
    }

    /// Retrieves the Swing component for a live surface owned by this host.
    public SwingPanel panel(WindowSurface surface) {
        SwingEventLoop.check();
        if (!(surface instanceof SwingWindowSurface window) || !windows.contains(window)) {
            throw new IllegalArgumentException("Expected a live window of this Swing host");
        }
        return window.panel();
    }

    /// Overrides automatic look-and-feel detection until the next change.
    public void setSystemAppearance(SystemAppearance next) { appearance.set(next); }

    /// Overrides automatic toolkit interaction-hints detection until the next change.
    public void setInteractionHints(InteractionHints next) { interactionHints.set(next); }

    /// Immutable host-OS platform behavior capability.
    private static final PlatformBehaviorCapability BEHAVIOR = new PlatformBehaviorCapability() {
        @Override public PlatformBehavior currentBehavior() { return PlatformBehavior.current(); }
        @Override public void setListener(@Nullable java.util.function.Consumer<PlatformBehavior> listener) {}
    };

    /// Offers only services available through Swing and AWT.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == PlatformBehaviorCapability.class) return type.cast(BEHAVIOR);
        if (type == ClipboardCapability.class) return type.cast(clipboard);
        if (type == DesktopLaunchCapability.class) return type.cast(desktop);
        if (type == DisplayTopologyCapability.class) return type.cast(displays);
        if (type == SystemAppearanceCapability.class) return type.cast(appearance);
        if (type == InteractionHintsCapability.class) return type.cast(interactionHints);
        return null;
    }

    /// Detaches remaining panels and stops all host-owned notifications on the EDT.
    @Override public void close() {
        SwingEventLoop.check();
        if (closed) return;
        closed = true;
        displays.setListener(null);
        try (loop; clipboard; appearance; interactionHints) {
            for (var window : List.copyOf(windows)) window.close();
        }
    }
}
