package org.glavo.oruto.app.tests;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.app.AppLifecycleState;
import org.glavo.oruto.app.AppLifetime;
import org.glavo.oruto.app.DesktopLifetime;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.app.SingleViewLifetime;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.ShutdownReason;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.host.AppActivationCapability;
import org.glavo.oruto.spi.host.AppActivationEvent;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests sealed {@link AppLifetime}, shutdown veto interception, close policies, single-view mounting,
/// and cold-start buffered activation event delivery.
@NotNullByDefault
final class AppLifetimeAndActivationTest {
    /// Verifies cold-start queued OpenURI/OpenFiles/Relaunch events drain immediately on registration.
    @Test
    void drainsColdStartActivationEventsInOrder() throws Exception {
        var host = new VirtualOutputHost();
        URI deepLink = URI.create("oruto://docs/getting-started");
        URI fileURI = URI.create("file:///tmp/example.txt");
        Path workDir = Path.of("/tmp");
        host.emitActivation(new AppActivationEvent.OpenURI(deepLink));
        host.emitActivation(new AppActivationEvent.OpenFiles(List.of(fileURI)));
        host.emitActivation(new AppActivationEvent.Relaunch(List.of("--tab=2"), workDir));
        host.emitActivation(new AppActivationEvent.Background());

        var config = org.glavo.oruto.app.AppLaunchConfig.builder("Activation Test", new Size(640, 480))
                .smoke(true)
                .build();
        var received = new ArrayList<AppActivationEvent>();
        var stateAfterBg = new AtomicReference<@Nullable AppLifecycleState>();
        var stateAfterFg = new AtomicReference<@Nullable AppLifecycleState>();

        OrutoApp.runLifetimeWithHost(host, config, lifetime -> {
            assertInstanceOf(DesktopLifetime.class, lifetime);
            lifetime.onActivation(received::add);
            stateAfterBg.set(lifetime.lifecycleState().peek());
            host.emitActivation(new AppActivationEvent.Foreground());
            stateAfterFg.set(lifetime.lifecycleState().peek());
        });

        assertEquals(5, received.size());
        assertEquals(new AppActivationEvent.OpenURI(deepLink), received.get(0));
        assertEquals(new AppActivationEvent.OpenFiles(List.of(fileURI)), received.get(1));
        assertEquals(new AppActivationEvent.Relaunch(List.of("--tab=2"), workDir), received.get(2));
        assertInstanceOf(AppActivationEvent.Background.class, received.get(3));
        assertInstanceOf(AppActivationEvent.Foreground.class, received.get(4));
        assertEquals(AppLifecycleState.BACKGROUND, stateAfterBg.get());
        assertEquals(AppLifecycleState.ACTIVE, stateAfterFg.get());
        host.close();
    }

    /// Verifies DesktopLifetime shutdown veto via ShutdownRequest.cancel() and exit code tracking.
    @Test
    void supportsShutdownVetoAndExitPolicies() throws Exception {
        try (var host = new VirtualOutputHost()) {
            var config = org.glavo.oruto.app.AppLaunchConfig.builder("Desktop Veto Test", new Size(640, 480))
                    .closePolicy(WindowClosePolicy.EXIT_WHEN_PRIMARY_CLOSED)
                    .smoke(true)
                    .build();
            var veto = new AtomicBoolean(true);
            var reasons = new ArrayList<ShutdownReason>();

            OrutoApp.runLifetimeWithHost(host, config, lifetime -> {
                assertInstanceOf(DesktopLifetime.class, lifetime);
                var desktop = (DesktopLifetime) lifetime;
                var wm = desktop.windowManager();
                var win1 = wm.open(WindowSpec.of(new WindowDescriptor("Primary", new Size(400, 300), true, true),
                        _ -> BoxWidget.create()).primary(true));
                var win2 = wm.open(WindowSpec.of(new WindowDescriptor("Secondary", new Size(400, 300), true, true),
                        _ -> BoxWidget.create()).primary(false));

                desktop.onShutdownRequested(req -> {
                    reasons.add(req.reason());
                    if (veto.get()) req.cancel();
                });

                // Reassigning primary role makes closing original win1 keep win2 alive.
                wm.setPrimaryWindow(win2);
                assertTrue(win2.isPrimary());
                assertFalse(win1.isPrimary());
                win1.close();
                assertTrue(win2.isOpen());
                assertFalse(host.isExiting());

                // Explicit shutdown is vetoed while veto is true.
                assertFalse(desktop.shutdown(42));
                assertTrue(win2.isOpen());
                assertFalse(host.isExiting());
                assertEquals(AppLifecycleState.ACTIVE, desktop.lifecycleState().peek());

                // Switching to EXIT_WHEN_LAST_CLOSED and allowing shutdown exits cleanly.
                desktop.setClosePolicy(WindowClosePolicy.EXIT_WHEN_LAST_CLOSED);
                assertEquals(WindowClosePolicy.EXIT_WHEN_LAST_CLOSED, desktop.closePolicy());
                veto.set(false);
                assertTrue(desktop.shutdown(7));
                assertEquals(7, desktop.exitCode());
                assertFalse(win2.isOpen());
                assertTrue(host.isExiting());
                assertEquals(List.of(ShutdownReason.EXPLICIT_REQUEST, ShutdownReason.EXPLICIT_REQUEST), reasons);
            });
        }
    }

    /// Verifies EXIT_WHEN_PRIMARY_CLOSED closes remaining secondary windows when the primary window closes.
    @Test
    void primaryClosedPolicyTriggersShutdownAndRespectsVeto() throws Exception {
        try (var host = new VirtualOutputHost()) {
            var config = org.glavo.oruto.app.AppLaunchConfig.builder("Primary Policy", new Size(640, 480))
                    .closePolicy(WindowClosePolicy.EXIT_WHEN_PRIMARY_CLOSED)
                    .smoke(true)
                    .build();
            var lastReason = new AtomicReference<@Nullable ShutdownReason>();
            var veto = new AtomicBoolean(true);

            OrutoApp.runLifetimeWithHost(host, config, lifetime -> {
                var desktop = assertInstanceOf(DesktopLifetime.class, lifetime);
                var wm = desktop.windowManager();
                var primary = wm.open(WindowSpec.of(new WindowDescriptor("Main", new Size(400, 300), true, true),
                        _ -> BoxWidget.create()).primary(true));
                var secondary = wm.open(WindowSpec.of(new WindowDescriptor("Tools", new Size(200, 300), true, true),
                        _ -> BoxWidget.create()).primary(false));

                desktop.onShutdownRequested(req -> {
                    lastReason.set(req.reason());
                    if (veto.get()) req.cancel();
                });

                primary.close();
                assertEquals(ShutdownReason.PRIMARY_WINDOW_CLOSED, lastReason.get());
                assertTrue(secondary.isOpen());
                assertFalse(host.isExiting());

                veto.set(false);
                assertTrue(wm.requestShutdown(ShutdownReason.OS_SESSION_ENDING));
                assertEquals(ShutdownReason.OS_SESSION_ENDING, lastReason.get());
                assertFalse(secondary.isOpen());
                assertTrue(host.isExiting());
            });
        }
    }

    /// Verifies SingleViewLifetime mounts a root view without desktop multi-window assumptions.
    @Test
    void singleViewLifetimeMountsRootAndRequestsFinish() throws Exception {
        var delegate = new VirtualOutputHost();
        var singleHost = new NamedHostProxy(delegate, "android");
        var config = org.glavo.oruto.app.AppLaunchConfig.builder("Mobile App", new Size(400, 800))
                .smoke(true)
                .build();
        var rootWidget = BoxWidget.create().testTag("single-root");
        var mountedTag = new AtomicReference<@Nullable String>();
        var finished = new AtomicBoolean();

        try {
            OrutoApp.runLifetimeWithHost(singleHost, config, lifetime -> {
                var single = assertInstanceOf(SingleViewLifetime.class, lifetime);
                single.setRoot(_ -> rootWidget);
                single.scope().onDispose(() -> {});
                assertEquals(AppLifecycleState.ACTIVE, single.lifecycleState().peek());
                finished.set(single.requestFinish());
                if (single.root() != null) mountedTag.set(single.root().testTag());
            });
            assertTrue(finished.get());
            assertTrue(delegate.isExiting());
        } finally {
            delegate.close();
        }
    }

    /// Delegates to {@link VirtualOutputHost} while overriding {@link #name()} to select {@link SingleViewLifetime}.
    @NotNullByDefault
    private static final class NamedHostProxy implements PlatformHost {
        /// Wrapped virtual host.
        private final VirtualOutputHost delegate;
        /// Reported platform host name.
        private final String name;

        /// Creates a proxy reporting {@code name}.
        NamedHostProxy(VirtualOutputHost delegate, String name) {
            this.delegate = delegate;
            this.name = name;
        }

        @Override public String name() { return name; }
        @Override public HostEventLoop eventLoop() { return delegate.eventLoop(); }
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) { return delegate.createWindow(descriptor); }
        @Override public long nanoTime() { return delegate.nanoTime(); }
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == AppActivationCapability.class ? delegate.queryCapability(type) : delegate.queryCapability(type);
        }
        @Override public void close() { delegate.close(); }
    }
}
