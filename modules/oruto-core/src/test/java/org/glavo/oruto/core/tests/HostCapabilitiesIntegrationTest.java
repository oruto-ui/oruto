package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.spi.a11y.*;
import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.spi.surface.CursorCapability;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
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
            implements AccessibilityCapability, IMEInputCapability, ClipboardCapability, CursorCapability {
        /// Deterministic presentation timestamp.
        long now;
        /// Last shape requested by the session.
        CursorShape cursor = CursorShape.DEFAULT;

        /// Advances only when requested by the test.
        @Override public long nanoTime() { return now; }

        /// Records native hover feedback.
        @Override public void setCursor(CursorShape shape) { cursor = shape; }

        /// Scheduled event callbacks.
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        /// Semantic subscription endpoint.
        @Nullable AccessibilityBridgeHandler bridge;
        /// Active input sink.
        @Nullable Consumer<IMEEvent> listener;
        /// Last placement.
        @Nullable IMEAnchor anchor;
        /// Last active mode.
        @Nullable IMEInputMode mode;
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
            return new WindowHostSession(this, this, new UIRuntime(), (s, scene, damage) -> true,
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
        @Override public void setActive(boolean active, IMEInputMode value) { mode = active ? value : null; }

        /// Records window coordinates.
        @Override public void updateAnchor(IMEAnchor value) { anchor = value; }

        /// Records explicit disconnects.
        @Override public void cancelComposition() { cancelled++; }

        /// Replaces composition delivery.
        @Override public void setListener(@Nullable Consumer<IMEEvent> value) { listener = value; }

        /// Publishes a candidate or result.
        void compose(IMEEventKind kind, String text) {
            Objects.requireNonNull(listener).accept(new IMEEvent(kind, text, -1, -1,
                    List.of(new IMECompositionClause(0, text.length(), true)), text.length(), text.length()));
        }

        /// Tracks attempted writes as well as content.
        @Override public void write(DataTransfer value) { writes++; data = value; }

        /// Returns the current transfer.
        @Override public CompletableFuture<DataTransfer> readAsync() { return CompletableFuture.completedFuture(data); }

        /// Tests local availability.
        @Override public boolean hasFormat(String mime) { return data.hasMime(mime); }
    }

    /// A stationary mouse, accessibility provider and IME observe one independent render tick.
    @Test void visualFeedback() {
        var host = new Desktop();
        var field = TextInput.of("abc");
        field.fixedSize(80, 30);
        var root = ColumnWidget.create().children(field);
        root.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(),
                new ScalarMotion.Tween(0, 60, 0, 1_000_000_000L, new CompositionCurve.Linear(), CompositionRepeat.ONCE),
                new ScalarMotion.Tween(0, 20, 0, 1_000_000_000L, new CompositionCurve.Linear(), CompositionRepeat.ONCE)));
        try (var session = host.open()) {
            session.mount(root);
            var bridge = Objects.requireNonNull(host.bridge);
            bridge.onClientAttached();
            assertTrue(session.runtime().focusManager().requestFocus(new FocusTarget(field), true));
            host.compose(IMEEventKind.UPDATE_PREEDIT, "xyz");
            host.listener().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                    10, 15, 0, 0, 0, 0, 0, host.now));
            session.commit();
            var anchor = Objects.requireNonNull(host.anchor);
            var before = Objects.requireNonNull(bridge.node(field.nodeId()));
            assertEquals(CursorShape.TEXT, host.cursor);
            long version = session.runtime().commitVersion();
            host.now = 500_000_000;
            host.listener().onPaintRequested();
            assertEquals(version, session.runtime().commitVersion());
            var after = Objects.requireNonNull(bridge.node(field.nodeId()));
            assertEquals(before.logicalBounds().x() + 30, after.logicalBounds().x());
            assertEquals(before.logicalBounds().y() + 10, after.logicalBounds().y());
            assertEquals(100, after.logicalBounds().maxX());
            assertEquals(after, bridge.hitTest(40, 20));
            assertNull(bridge.hitTest(10, 15));
            assertEquals(CursorShape.DEFAULT, host.cursor);
            var moved = Objects.requireNonNull(host.anchor);
            assertEquals(anchor.caretLogical().x() + 30, moved.caretLogical().x());
            assertEquals(anchor.caretLogical().y() + 10, moved.caretLogical().y());
            assertEquals(anchor.targetClauseLogical().x() + 30, moved.targetClauseLogical().x());
            assertEquals(anchor.targetClauseLogical().y() + 10, moved.targetClauseLogical().y());
            assertEquals(anchor.orientation(), moved.orientation());
            assertEquals(version, session.runtime().commitVersion());
        }
    }

    /// Focus transfer cancels composition and blocks old callbacks.
    @Test void composition() {
        var host = new Desktop();
        var submitted = new AtomicInteger();
        var field = TextInput.of("abc").onSubmit(submitted::incrementAndGet);
        var secret = TextInput.of("secret").passwordMode(true);
        try (var session = host.open()) {
            session.mount(ColumnWidget.create().children(field, secret));
            var focus = session.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(field), true));
            assertEquals(IMEInputMode.TEXT, host.mode);
            field.select(1, 2);
            host.compose(IMEEventKind.UPDATE_PREEDIT, "A");
            session.commit();
            assertNotNull(host.anchor);
            assertEquals("aAc", field.displayText());
            assertEquals("abc", field.text());
            var enter = new HostKeyEvent(HostKeyAction.DOWN, 13, 0, null, 0, 0, 0x28, null, null, false);
            session.onKeyEvent(enter);
            assertEquals(0, submitted.get());
            assertEquals("aAc", field.text());
            host.compose(IMEEventKind.UPDATE_PREEDIT, "B");
            host.compose(IMEEventKind.COMMIT, "C");
            assertEquals("aACc", field.text());
            session.onKeyEvent(enter);
            assertEquals(1, submitted.get());
            assertTrue(focus.requestFocus(new FocusTarget(secret), true));
            assertEquals(IMEInputMode.PASSWORD, host.mode);
            host.compose(IMEEventKind.COMMIT, "leak");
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
            host.compose(IMEEventKind.UPDATE_PREEDIT, "AB");
            session.commit();
            var anchor = Objects.requireNonNull(host.anchor);
            assertEquals(IMETextOrientation.VERTICAL_LR, anchor.orientation());
            assertEquals(1, anchor.caretLogical().height());
            assertTrue(anchor.targetClauseLogical().height() > 1);
            host.compose(IMEEventKind.CANCEL, "");
            assertEquals("A", field.displayText());
        }
    }

    /// Paste must not follow focus to another input, and passwords cannot be cut or copied.
    @Test void clipboard() {
        var host = new Desktop();
        var field = TextInput.of("hello");
        var secret = TextInput.of("secret").passwordMode(true);
        try (var session = host.open()) {
            session.mount(ColumnWidget.create().children(field, secret));
            var focus = session.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(field), true));
            field.select(1, 4);
            boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
            int primary = mac ? KeyEvent.META : KeyEvent.CTRL;
            Consumer<Integer> shortcut = key ->
                    session.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, key, 0, null, primary, 0,
                            key >= 'A' && key <= 'Z' ? 0x04 + (key - 'A') : 0,
                            key >= 'A' && key <= 'Z' ? String.valueOf((char) (key + 32)) : null,
                            key >= 'A' && key <= 'Z' ? String.valueOf((char) key.intValue()) : null,
                            false));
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
        var list = VirtualListWidget.of(rows, i -> i, (row, index) -> Button.of("Row " + row.peek(), () -> {}), 32);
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
