package org.glavo.oruto.app.swing;

import java.util.function.Function;
import javax.swing.SwingUtilities;
import org.glavo.oruto.app.AppContext;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.app.OrutoSession;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.RenderExecutor;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.platform.swing.SwingPlatformHost;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A non-blocking, EDT-confined application context shared by independently disposable panels.
/// Close this context when the Swing container is permanently retired.
@NotNullByDefault
public final class OrutoSwingContext implements AutoCloseable {
    /// Panel defaults.
    private final AppLaunchConfig config;
    /// Swing services and scheduling.
    private final SwingPlatformHost host;
    /// Shared application lifetime.
    private final OrutoSession session;

    /// Individual panels must never exit the host application or close their siblings.
    private OrutoSwingContext(AppLaunchConfig config, SwingPlatformHost host) {
        this.config = config;
        this.host = host;
        session = OrutoApp.attachWindowless(host, config);
        session.windows().closePolicy(WindowClosePolicy.MANUAL);
    }

    /// Attaches to the current EDT and borrows any caller-supplied assets and executor.
    public static OrutoSwingContext create(AppLaunchConfig config) {
        var host = SwingPlatformHost.attach();
        try {
            return new OrutoSwingContext(config, host);
        } catch (RuntimeException | Error failure) {
            try (host) { throw failure; }
        }
    }

    /// Shared application state.
    public AppContext context() { return session.context(); }
    /// EDT platform services.
    public SwingPlatformHost host() { return host; }
    /// Non-blocking application lifecycle.
    public OrutoSession session() { return session; }
    /// Publishes a host look-and-feel change.
    public void setSystemAppearance(SystemAppearance appearance) { host.setSystemAppearance(appearance); }

    /// Creates a panel using the configured executor or inline presentation by default.
    public OrutoPanel createPanel(Function<AppContext, Widget> rootBuilder) {
        return createPanel(rootBuilder, config.renderExecutor());
    }

    /// Selects inline or dedicated presentation for this panel and its popups.
    public OrutoPanel createPanel(Function<AppContext, Widget> rootBuilder, RenderThreadingMode mode) {
        return createPanel(rootBuilder, RenderExecutor.fromMode(mode));
    }

    /// Borrows a per-panel executor, or uses the context default when null.
    public OrutoPanel createPanel(Function<AppContext, Widget> rootBuilder, @Nullable RenderExecutor executor) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Must be called on the Swing Event Dispatch Thread");
        }
        var descriptor = config.windowDescriptor();
        var surface = host.createWindow(descriptor);
        var panel = new OrutoPanel(host.panel(surface));
        try {
            panel.bind(session.adoptWindow(surface, descriptor, rootBuilder, executor), context());
            return panel;
        } catch (RuntimeException | Error failure) {
            try (surface) { throw failure; }
        }
    }

    /// Drains all panels before releasing platform services.
    @Override public void close() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Must be called on the Swing Event Dispatch Thread");
        }
        try (host) { session.close(); }
    }
}
