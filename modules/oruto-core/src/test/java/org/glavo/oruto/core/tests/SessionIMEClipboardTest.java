package org.glavo.oruto.core.tests;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.ime.IMEAnchor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMETextOrientation;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostKeyAction;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Regression test verifying host clipboard shortcuts work on custom non-TextInput {@link TextInputClient}s.
@NotNullByDefault
final class SessionIMEClipboardTest {
    /// Minimal host exposing an in-memory clipboard capability and explicit job queue.
    @NotNullByDefault
    private static final class ClipboardHost extends WindowHostSessionTest.Host implements ClipboardCapability {
        /// Stored clipboard text.
        final AtomicReference<@Nullable String> text = new AtomicReference<>();
        /// Deferred tasks posted to the platform thread.
        final Deque<Runnable> jobs = new ArrayDeque<>();
        /// Optional change callback.
        private @Nullable Runnable listener;

        /// Exposes this mock clipboard.
        @Override
        public <C> @Nullable C queryCapability(Class<C> type) {
            return type.isInstance(this) ? type.cast(this) : super.queryCapability(type);
        }

        /// Enqueues a platform task for explicit draining.
        @Override
        public void post(Runnable task) {
            jobs.addLast(task);
        }

        /// Writes plain text to the mock clipboard.
        @Override
        public void write(DataTransfer value) {
            text.set(value.getText());
            if (listener != null) listener.run();
        }

        /// Returns the current mock clipboard contents asynchronously.
        @Override
        public CompletableFuture<DataTransfer> readAsync() {
            @Nullable String current = text.get();
            return CompletableFuture.completedFuture(current == null ? DataTransfer.empty() : DataTransfer.ofText(current));
        }

        /// Reports plain text availability.
        @Override
        public boolean hasFormat(String mime) {
            return text.get() != null && "text/plain".equals(mime);
        }

        /// Registers the optional change listener.
        @Override
        public void setChangeListener(@Nullable Runnable listener) {
            this.listener = listener;
        }
    }

    /// Custom multiline {@link TextInputClient} independent of {@code TextInput}.
    @NotNullByDefault
    private static final class MultilineClient extends Widget implements TextInputClient {
        /// Current document buffer.
        String value = "hello";
        /// Selection endpoints in UTF-16 code units.
        int selStart, selEnd;
        /// Monotonic revision counter.
        long revision = 1L;

        /// Accepts edits unconditionally.
        @Override public boolean acceptsEdits() { return true; }
        /// No active composition.
        @Override public boolean hasPreedit() { return false; }
        /// Participates in host clipboard shortcuts.
        @Override public boolean supportsHostClipboardShortcuts() { return true; }
        /// Preserves newlines on paste.
        @Override public boolean stripsNewlinesOnPaste() { return false; }
        /// Returns the current buffer.
        @Override public String plainText() { return value; }
        /// Returns selection start.
        @Override public int selectionStartUTF16() { return selStart; }
        /// Returns selection end.
        @Override public int selectionEndUTF16() { return selEnd; }
        /// Updates selection range.
        @Override public void select(int start, int end) { selStart = start; selEnd = end; }
        /// Applies a matching clipboard replacement preserving line breaks.
        @Override public boolean applyClipboardReplacement(long connection, long rev, int start, int end, String text) {
            if (connection != 1L || rev != revision || start != selStart || end != selEnd) return false;
            value = value.substring(0, start) + text + value.substring(end);
            selStart = selEnd = start + text.length();
            revision++;
            return true;
        }
        /// No key handling needed for this test.
        @Override public void handleKey(RoutedEventContext<KeyEvent> context) {}
        /// Nothing to reset on blur.
        @Override public void focusLost() {}
        /// Stable connection id.
        @Override public long sessionId() { return 1L; }
        /// Current edit revision.
        @Override public long editRevision() { return revision; }
        /// Unused IME callback.
        @Override public void applyIMEEvent(IMEEvent event) {}
        /// Unused transaction callback.
        @Override public EditApplyResult applyTextEdit(TextEditTransaction transaction) {
            return EditApplyResult.REJECTED_STALE;
        }
        /// Fixed anchor rectangle.
        @Override public IMEAnchor imeAnchor() {
            return new IMEAnchor(Rect.EMPTY, Rect.EMPTY, IMETextOrientation.HORIZONTAL);
        }
        /// Fills the tight root constraints.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
    }

    /// Sends a primary-shortcut key-down event with Ctrl held.
    private static void sendPrimary(ClipboardHost host, PhysicalKey key, int vk) {
        host.listener().onKeyEvent(new HostKeyEvent(
                HostKeyAction.DOWN, vk, 0, null, 0x02,
                host.nanoTime(), key.hidUsageCode(), null, null, false));
    }

    /// Ctrl+A/C/X/V operate on a custom multiline TextInputClient and preserve newlines on paste.
    @Test
    void clipboardShortcutsWorkOnCustomMultilineClient() {
        var host = new ClipboardHost();
        var ui = new UIRuntime();
        var field = new MultilineClient();
        field.focusable(true);
        try (var session = new WindowHostSession(host, host, ui, (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.mount(field);
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(field), false));

            sendPrimary(host, PhysicalKey.A, 'A');
            assertEquals(0, field.selStart);
            assertEquals(5, field.selEnd);

            sendPrimary(host, PhysicalKey.C, 'C');
            assertEquals("hello", host.text.get());
            assertEquals("hello", field.value);

            sendPrimary(host, PhysicalKey.X, 'X');
            assertEquals("hello", host.text.get());
            assertEquals("", field.value);

            host.text.set("line1\nline2");
            sendPrimary(host, PhysicalKey.V, 'V');
            while (!host.jobs.isEmpty()) host.jobs.removeFirst().run();
            assertEquals("line1\nline2", field.value);
        }
    }
}
