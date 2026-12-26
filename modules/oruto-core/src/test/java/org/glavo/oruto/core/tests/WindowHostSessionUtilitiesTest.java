package org.glavo.oruto.core.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
        /// Last payload written through the mock clipboard.
        private final AtomicReference<@Nullable String> written = new AtomicReference<>();
        /// Simulated local write.
        @Override public void write(DataTransfer value) {
            written.set(value.getText());
            if (changes != null) changes.run();
        }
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
            assertEquals(org.glavo.oruto.core.focus.FocusOrigin.WINDOW_RESTORE, focus.currentFocusOrigin());
            assertTrue(focus.isFocusVisible());
            assertNotNull(window.options);
            session.onFocusChanged(false);
            session.mount(TextInput.of("replacement"));
            session.onFocusChanged(true);
            assertNull(focus.currentFocus());
        }
    }

    /// All twelve function key positions reach the shortcut filter without printable text.
    @Test void functionRow() {
        var host = new WindowHostSessionTest.Host();
        var runtime = new UiRuntime();
        var keys = new ArrayList<PhysicalKey>();
        try (var session = new WindowHostSession(host, host, runtime, (surface, scene, damage) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(Button.of("Root"));
            runtime.inputDispatcher().setKeyFilter(key -> keys.add(key.physicalKey()));
            for (int i = 1; i <= 12; i++) {
                session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 111 + i, 0, null, 0, i));
                assertEquals(PhysicalKey.valueOf("F" + i), keys.get(i - 1));
            }
        }
    }

    /// Read-only fields keep Ctrl+A and Ctrl+C working while blocking cut and paste.
    @Test void readOnlyCopyAndSelectAll() {
        var host = new Host();
        var window = new Window();
        var field = TextInput.of("readonly").readOnly(true);
        boolean mac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
        int primary = mac ? org.glavo.oruto.core.input.KeyEvent.META : org.glavo.oruto.core.input.KeyEvent.CTRL;
        try (var session = window.open(host)) {
            session.mount(field);
            assertTrue(session.runtime().focusManager().requestFocus(new FocusTarget(field), true));
            field.select(0, 0);
            session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 'A', 0, null, primary, 1));
            assertEquals(0, field.selectionStartUtf16());
            assertEquals(8, field.selectionEndUtf16());
            session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 'C', 0, null, primary, 2));
            assertEquals("readonly", host.written.get());
            session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 'X', 0, null, primary, 3));
            assertEquals("readonly", field.text());
        }
    }
}
