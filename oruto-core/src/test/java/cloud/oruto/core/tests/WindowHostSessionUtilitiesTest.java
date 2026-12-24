package cloud.oruto.core.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.host.*;
import cloud.oruto.spi.clipboard.*;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.ime.*;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Host-level subscriptions survive individual windows and editor changes.
@NotNullByDefault
class WindowHostSessionUtilitiesTest {
    /// Shared native services.
    @NotNullByDefault
    private static final class Host extends WindowHostSessionTest.Host implements SystemPowerCapability,
            ClipboardCapability, DesktopLaunchCapability {
        /// Installed native callback.
        private @Nullable Consumer<SystemPowerState> power;
        /// Installed selection callback.
        private @Nullable Runnable changes;
        /// Non-null registrations.
        private int subscriptions;
        /// Supplies the same service to both sessions.
        @Override public <C> @Nullable C queryCapability(Class<C> type) { return type.isInstance(this) ? type.cast(this) : null; }
        /// Initial snapshot.
        @Override public SystemPowerState currentPowerState() { return SystemPowerState.UNKNOWN; }
        /// Counts platform registrations.
        @Override public void setListener(@Nullable Consumer<SystemPowerState> callback) {
            power = callback;
            if (callback != null) subscriptions++;
        }
        /// Replaces the platform hook.
        @Override public void setChangeListener(@Nullable Runnable listener) { changes = listener; }
        /// Simulated local write.
        @Override public void write(DataTransfer value) { if (changes != null) changes.run(); }
        /// Empty selection.
        @Override public CompletableFuture<DataTransfer> readAsync() { return CompletableFuture.completedFuture(DataTransfer.empty()); }
        /// No formats.
        @Override public boolean hasFormat(String mime) { return false; }
        /// No external launch during tests.
        @Override public CompletableFuture<Boolean> openUri(URI uri) { throw new AssertionError(); }
        /// No external launch during tests.
        @Override public CompletableFuture<Boolean> openPath(Path path) { throw new AssertionError(); }
        /// No external launch during tests.
        @Override public CompletableFuture<Boolean> revealInFileManager(Path path) { throw new AssertionError(); }
    }

    /// Captures editor activation independently of the host callbacks.
    @NotNullByDefault
    private static final class Window extends WindowHostSessionTest.Host implements ImeInputCapability {
        /// Most recent editor defaults.
        private @Nullable ImeInputOptions options;
        /// Exposes the window IME.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == ImeInputCapability.class ? type.cast(this) : null;
        }
        /// Legacy activation.
        @Override public void setActive(boolean active, ImeInputMode mode) { setActive(active, ImeInputOptions.of(mode)); }
        /// Records hints.
        @Override public void setActive(boolean active, ImeInputOptions value) { options = active ? value : null; }
        /// No composition in this mock.
        @Override public void setListener(@Nullable Consumer<ImeEvent> listener) {}
        /// Ignores positioning.
        @Override public void updateAnchor(ImeAnchor anchor) {}
        /// No pending preedit.
        @Override public void cancelComposition() {}
        /// Inline presentation.
        WindowHostSession open(Host host) {
            return new WindowHostSession(host, this, new UiRuntime(), (s, scene, damage) -> true,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);
        }
    }

    /// Exercises fan-out, idempotent removal, environment updates and active option changes.
    @Test void sessions() {
        var host = new Host();
        var window = new Window();
        var field = TextInput.of("a").inputMode(ImeInputMode.EMAIL).autocorrect(false);
        var changes = new AtomicInteger();
        var updates = new AtomicInteger();
        try (var session = window.open(host)) {
            session.mount(field);
            assertSame(host, field.environment().get(Environment.DESKTOP_LAUNCH));
            assertEquals(SystemPowerState.UNKNOWN, field.environment().get(Environment.SYSTEM_POWER));
            assertTrue(session.runtime().focusManager().requestFocus(new FocusTarget(field), true));
            assertEquals(ImeInputOptions.of(ImeInputMode.EMAIL), window.options);
            session.runtime().runEventBatch(() -> field.inputMode(ImeInputMode.SEARCH).autocorrect(false));
            session.commit();
            assertEquals(ImeInputOptions.of(ImeInputMode.SEARCH).withAutocorrect(false), window.options);
            session.runtime().runEventBatch(() -> field.passwordMode(true).autocorrect(true));
            session.commit();
            assertEquals(ImeInputOptions.of(ImeInputMode.PASSWORD), window.options);
            session.setPowerStateListener(_ -> updates.incrementAndGet());
            assertNull(host.changes);
            var remove = session.observeClipboardChanges(changes::incrementAndGet);
            try (var second = new Window().open(host)) {
                second.mount(TextInput.create());
                second.observeClipboardChanges(changes::incrementAndGet);
                assertEquals(1, host.subscriptions);
                var value = new SystemPowerState(PowerSource.BATTERY, 12, false, true);
                Objects.requireNonNull(host.power).accept(value);
                session.commit();
                assertEquals(1, updates.get());
                assertEquals(value, field.environment().get(Environment.SYSTEM_POWER));
                assertEquals(value, second.systemPowerState());
                host.write(DataTransfer.empty());
                assertEquals(2, changes.get());
                remove.run();
                remove.run();
                host.write(DataTransfer.empty());
                assertEquals(3, changes.get());
            }
            assertNull(host.changes);
            assertNotNull(host.power);
        }
        assertNull(host.power);
    }

    /// Deactivation disconnects IME and restoration requires the original live mount.
    @Test void windowRestoration() {
        var window = new Window();
        var field = TextInput.of("saved");
        try (var session = window.open(new Host())) {
            session.mount(field);
            var focus = session.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(field), true));
            session.onFocusChanged(false);
            assertNull(focus.currentFocus());
            assertFalse(session.isWindowFocused());
            assertFalse(field.environment().get(Environment.WINDOW_FOCUSED));
            assertNull(window.options);
            session.onFocusChanged(true);
            assertTrue(session.isWindowFocused());
            assertSame(field, java.util.Objects.requireNonNull(focus.currentFocus()).widget());
            assertEquals(cloud.oruto.core.focus.FocusOrigin.WINDOW_RESTORE, focus.currentFocusOrigin());
            assertTrue(focus.isFocusVisible());
            assertNotNull(window.options);
            session.onFocusChanged(false);
            session.mount(TextInput.of("replacement"));
            session.onFocusChanged(true);
            assertNull(focus.currentFocus());
        }
    }
}
