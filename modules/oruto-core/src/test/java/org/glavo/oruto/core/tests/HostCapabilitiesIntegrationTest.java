package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.VirtualList;
import org.glavo.oruto.spi.a11y.*;
import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostKeyAction;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Native capability lifetimes exercised without an OS window.
@NotNullByDefault
final class HostCapabilitiesIntegrationTest {
    /// In-memory platform whose async completions are explicitly pumped.
    @NotNullByDefault
    private static final class Desktop extends WindowHostSessionTest.Host
            implements AccessibilityCapability, ImeInputCapability, ClipboardCapability {
        /// Scheduled event callbacks.
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        /// Semantic subscription endpoint.
        @Nullable AccessibilityBridgeHandler bridge;
        /// Active input sink.
        @Nullable Consumer<ImeEvent> listener;
        /// Last placement.
        @Nullable ImeAnchor anchor;
        /// Last active mode.
        @Nullable ImeInputMode mode;
        /// Native cancellation count.
        int cancelled;
        /// Clipboard writes.
        int writes;
        /// Local clipboard.
        DataTransfer data = DataTransfer.empty();
        /// Most recently published version.
        long version;

        /// Creates an inline host session.
        WindowHostSession open() {
            var tracker = new ResourceLifecycleTracker();
            tracker.registerBorrowed(ResourceKey.of(new FontResourceId(1)), () -> {});
            return new WindowHostSession(this, this, new UiRuntime(), (s, scene, damage) -> true,
                    tracker, RenderThreadingMode.INLINE);
        }

        /// Offers all three capabilities.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type.isInstance(this) ? type.cast(this) : null;
        }

        /// Records deferred tasks.
        @Override public void post(Runnable task) { queue.add(task); }

        /// Records attachment.
        @Override public void setHandler(@Nullable AccessibilityBridgeHandler value) { bridge = value; }

        /// Records patch publication.
        @Override public void notifyTreeUpdated(long v, @Unmodifiable List<Long> ids, @Nullable Long focus) {
            version = v;
        }

        /// Binds the active editor.
        @Override public void setActive(boolean active, ImeInputMode value) { mode = active ? value : null; }

        /// Records window coordinates.
        @Override public void updateAnchor(ImeAnchor value) { anchor = value; }

        /// Records explicit disconnects.
        @Override public void cancelComposition() { cancelled++; }

        /// Replaces composition delivery.
        @Override public void setListener(@Nullable Consumer<ImeEvent> value) { listener = value; }

        /// Publishes a candidate or result.
        void compose(ImeEventKind kind, String text) {
            Objects.requireNonNull(listener).accept(new ImeEvent(kind, text, -1, -1,
                    List.of(new ImeCompositionClause(0, text.length(), true)), text.length(), text.length()));
        }

        /// Tracks attempted writes as well as content.
        @Override public void write(DataTransfer value) { writes++; data = value; }

        /// Returns the current transfer.
        @Override public CompletableFuture<DataTransfer> readAsync() { return CompletableFuture.completedFuture(data); }

        /// Tests local availability.
        @Override public boolean hasFormat(String mime) { return data.hasMime(mime); }
    }

    /// Focus transfer cancels composition and blocks old callbacks.
    @Test void composition() {
        var host = new Desktop();
        var submitted = new AtomicInteger();
        var field = TextInput.of("abc").onSubmit(submitted::incrementAndGet);
        var secret = TextInput.of("secret").passwordMode(true);
        try (var session = host.open()) {
            session.mount(Column.create().children(field, secret));
            var focus = session.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(field), true));
            assertEquals(ImeInputMode.TEXT, host.mode);
            field.select(1, 2);
            host.compose(ImeEventKind.UPDATE_PREEDIT, "A");
            session.commit();
            assertNotNull(host.anchor);
            assertEquals("aAc", field.displayText());
            assertEquals("abc", field.text());
            var enter = new HostKeyEvent(HostKeyAction.DOWN, 13, 0, null, 0, 0);
            session.onKeyEvent(enter);
            assertEquals(0, submitted.get());
            assertEquals("aAc", field.text());
            host.compose(ImeEventKind.UPDATE_PREEDIT, "B");
            host.compose(ImeEventKind.COMMIT, "C");
            assertEquals("aACc", field.text());
            session.onKeyEvent(enter);
            assertEquals(1, submitted.get());
            assertTrue(focus.requestFocus(new FocusTarget(secret), true));
            assertEquals(ImeInputMode.PASSWORD, host.mode);
            host.compose(ImeEventKind.COMMIT, "leak");
            assertEquals("secret", secret.text());
            focus.clearFocus();
            assertEquals(2, host.cancelled);
            assertNull(host.mode);
        }
        assertNull(host.listener);
    }

    /// Vertical selection and caret geometry use the same shaped text as the field.
    @Test void verticalAnchor() {
        var host = new Desktop();
        var field = TextInput.of("A").fonts(TestFonts.chain());
        try (var session = host.open()) {
            session.mount(field, Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_LR));
            assertTrue(session.runtime().focusManager().requestFocus(new FocusTarget(field), true));
            host.compose(ImeEventKind.UPDATE_PREEDIT, "AB");
            session.commit();
            var anchor = Objects.requireNonNull(host.anchor);
            assertEquals(ImeTextOrientation.VERTICAL_LR, anchor.orientation());
            assertEquals(1, anchor.caretLogical().height());
            assertTrue(anchor.targetClauseLogical().height() > 1);
            host.compose(ImeEventKind.CANCEL, "");
            assertEquals("A", field.displayText());
        }
    }

    /// Paste must not follow focus to another input, and passwords cannot be cut or copied.
    @Test void clipboard() {
        var host = new Desktop();
        var field = TextInput.of("hello");
        var secret = TextInput.of("secret").passwordMode(true);
        try (var session = host.open()) {
            session.mount(Column.create().children(field, secret));
            var focus = session.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(field), true));
            field.select(1, 4);
            boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
            int primary = mac ? KeyEvent.META : KeyEvent.CTRL;
            Consumer<Integer> shortcut = key ->
                    session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, key, 0, null, primary, 0));
            shortcut.accept(67);
            assertEquals("ell", host.data.getText());
            shortcut.accept(88);
            assertEquals("ho", field.text());
            shortcut.accept(86);
            host.queue.remove().run();
            assertEquals("hello", field.text());
            shortcut.accept(86);
            assertTrue(focus.requestFocus(new FocusTarget(secret), true));
            host.queue.remove().run();
            secret.select(0, 6);
            shortcut.accept(67);
            shortcut.accept(88);
            assertEquals("secret", secret.text());
            assertEquals("hello", field.text());
            assertEquals(2, host.writes);
        }
    }

    /// A list query materializes only a viewport after attachment.
    @Test void lazyProjection() {
        var host = new Desktop();
        var rows = Signal.of(IntStream.range(0, 100_000).boxed().toList());
        var list = VirtualList.of(rows, i -> i, (row, index) -> Button.of("Row " + row.peek(), () -> {}), 32);
        try (var session = host.open()) {
            session.mount(list);
            var bus = session.runtime().semanticsBus();
            var bridge = Objects.requireNonNull(host.bridge);
            assertEquals(0, bus.projectionCount());
            assertNull(bridge.root());
            bridge.onClientAttached();
            assertEquals(1, bus.projectionCount());
            var root = Objects.requireNonNull(bridge.root());
            assertEquals(A11yRole.LIST, root.role());
            assertTrue(bridge.realizeVirtualItem(root.id(), 50_000));
            assertEquals("Row 50000", Objects.requireNonNull(bridge.virtualItem(root.id(), 50_000)).name());
            assertEquals(session.runtime().commitVersion(), host.version);
            bridge.onClientDetached();
            assertFalse(bus.isSubscribed());
        }
        assertNull(host.bridge);
    }
}
