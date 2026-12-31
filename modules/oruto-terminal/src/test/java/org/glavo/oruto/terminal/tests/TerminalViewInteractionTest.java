package org.glavo.oruto.terminal.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.composition.MotionOpacityTrack;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.ime.IMEEvent;
import org.glavo.oruto.spi.ime.IMEEventKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.spi.surface.HostPointerKind;
import org.glavo.oruto.terminal.*;
import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end terminal interaction through the CPU presenter and a manual monotonic clock.
@NotNullByDefault
final class TerminalViewInteractionTest {
    /// Deterministic push transport including all guest-bound bytes.
    @NotNullByDefault
    private static final class Guest implements TerminalTransport {
        /// Input captured from keyboard, pointer and IME routes.
        final ByteArrayOutputStream input = new ByteArrayOutputStream();
        /// Host-side data callback.
        Consumer<byte[]> push = ignored -> {};
        /// Whether the mount still owns a live endpoint.
        boolean alive = true;

        /// Stores the session receiver.
        @Override public boolean startPush(Consumer<byte[]> output, Runnable eof) {
            push = output;
            return true;
        }

        /// Push transports must not start a polling reader.
        @Override public int read(byte[] buffer, int offset, int length) { throw new AssertionError(); }

        /// Records raw input.
        @Override public void write(byte[] data, int offset, int length) { input.write(data, offset, length); }

        /// Accepts any viewport.
        @Override public void resize(int columns, int rows) {}

        /// Whether the session is open.
        @Override public boolean isAlive() { return alive; }

        /// No child process is created.
        @Override public OptionalInt exitCode() { return OptionalInt.empty(); }

        /// Records ownership transfer.
        @Override public void close() { alive = false; }
    }

    /// Uses a real window host so composition frames do not imply UI commits.
    @NotNullByDefault
    private static final class Rig implements AutoCloseable {
        /// Virtual monotonic time.
        final AtomicLong time = new AtomicLong(1_000_000_000);
        /// Inline event loop.
        final VirtualOutputHost host = new VirtualOutputHost(time::get, 1);
        /// Pixel surface.
        final VirtualOutputSurface surface = host.createWindow(
                new WindowDescriptor("Terminal", new Size(240, 120), false, false));
        /// Single writer.
        final UIRuntime ui = new UIRuntime();
        /// CPU frame pump.
        final WindowHostSession window = new WindowHostSession(host, surface, ui,
                SurfacePresenter.of(new CPUSurfacePresenter()), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE);
        /// In-process guest.
        final Guest guest = new Guest();
        /// Fallback metrics keep geometry deterministic without a font provider.
        final TerminalWidget view = TerminalWidget.of(new TerminalSession(guest, 30, 7, 100))
                .owned(true).colorScheme(TerminalColorScheme.HIGH_CONTRAST).fontSize(13);

        /// Mounts and drains the initial title update.
        Rig(boolean reduced) {
            window.mount(view, Environment.empty().with(Environment.REDUCED_MOTION, reduced));
            host.drainPending();
            window.commit();
        }

        /// Advances the coalesced UI delivery.
        void output(String text) {
            guest.push.accept(text.getBytes(UTF_8));
            host.drainPending();
            window.commit();
            assertNull(ui.lastFailure());
        }

        /// Reads RGB independent of the native pixel order.
        int channels(int x, int y) {
            var data = surface.lastPresentedPixels();
            long index = (y * 240L + x) * 4;
            return Byte.toUnsignedInt(data.get(ValueLayout.JAVA_BYTE, index))
                    + Byte.toUnsignedInt(data.get(ValueLayout.JAVA_BYTE, index + 1))
                    + Byte.toUnsignedInt(data.get(ValueLayout.JAVA_BYTE, index + 2));
        }

        /// Dispatches one physical sample using the middle of a hit cell.
        void pointer(HostPointerAction action, int col, int row, int mods) {
            window.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action,
                    (col + .5f) * view.cellWidth(), (row + .5f) * view.cellHeight(), 0, 0, 1,
                    action == HostPointerAction.UP ? 0 : 1, mods, time.addAndGet(5_000_000)));
        }

        /// Dispatches a complete click.
        void click(int col, int row, int mods) {
            pointer(HostPointerAction.DOWN, col, row, mods);
            pointer(HostPointerAction.UP, col, row, mods);
            window.commit();
        }

        /// Releases the view and owned transport together.
        @Override public void close() {
            try (host) { window.close(); }
            assertFalse(guest.isAlive());
        }
    }

    /// No font installation is needed for color fills, box lines, blocks or decorations.
    @Test void proceduralGraphics() {
        try (var rig = new Rig(true)) {
            rig.output("\033[2J\033[H\033[48;2;255;0;0m  \033[0m\u2500\u2500\u2588\033[4:3;58;2;0;255;0m  ");
            assertEquals(255, rig.channels(3, 3));
            assertEquals(255, rig.channels(12, 3));
            assertEquals(765, rig.channels(34, 8));
            int join = Math.round(3 * rig.view.cellWidth());
            boolean continuous = false;
            int wave = 0;
            for (int y = 0; y < rig.view.cellHeight(); y++) {
                if (rig.channels(join - 1, y) > 0 && rig.channels(join, y) > 0) continuous = true;
                for (int x = 40; x < 54; x++) if (rig.channels(x, y) > 0) wave++;
            }
            assertTrue(continuous);
            assertTrue(wave > 6);
        }
    }

    /// Successive clicks select the word then its entire logical line, and links require explicit activation.
    @Test void selectionAndLinks() {
        try (var rig = new Rig(true)) {
            var uri = new AtomicReference<String>();
            rig.view.onLinkClick(uri::set);
            rig.output("\033[2J\033[Hhello world\r\n\033]8;;https://example.com/\007link\033]8;;\007");
            rig.click(1, 0, 0);
            assertEquals("", rig.view.selectedText());
            rig.click(1, 0, 0);
            assertEquals("hello", rig.view.copySelection());
            assertTrue(rig.channels(5, 4) > 0);
            rig.click(1, 0, 0);
            assertEquals("hello world", rig.view.selectedText());
            rig.click(2, 1, KeyEvent.CTRL);
            assertEquals("https://example.com/", uri.get());
            rig.pointer(HostPointerAction.DOWN, 0, 0, KeyEvent.ALT);
            rig.pointer(HostPointerAction.MOVE, 2, 1, KeyEvent.ALT);
            rig.pointer(HostPointerAction.UP, 2, 1, KeyEvent.ALT);
            assertEquals("hel\nlin", rig.view.selectedText());
        }
    }

    /// Unrelated focus paints must not expose an incomplete synchronized guest transaction.
    @Test void synchronizedPaint() {
        try (var rig = new Rig(true)) {
            rig.output("\033[2J\033[Hbefore");
            rig.output("\033[?2026h\033[Hmiddle");
            rig.view.requestFocus();
            rig.window.commit();
            assertTrue(rig.view.snapshot().text().contains("before"));
            rig.output("\033[Hfinish\033[?2026l");
            assertTrue(rig.view.snapshot().text().contains("finish"));
            assertEquals(Long.MAX_VALUE, rig.ui.nextDeadlineNanos());
        }
    }

    /// A stationary historical viewport does not follow incoming lines until it returns to the bottom.
    @Test void scrollback() {
        try (var rig = new Rig(true)) {
            rig.output("\033[2J\033[H" + "history\r\n".repeat(30));
            var axis = rig.view.verticalScrollPosition();
            assertTrue(axis.offset() > 0);
            assertEquals(axis.maxScrollExtent(), axis.offset());
            axis.jumpTo(2 * rig.view.cellHeight());
            rig.window.commit();
            long first = rig.view.snapshot().firstRow();
            rig.output("more\r\n".repeat(5));
            assertEquals(first, rig.view.snapshot().firstRow());
            assertTrue(axis.offset() < axis.maxScrollExtent());
            axis.jumpTo(axis.maxScrollExtent());
            rig.output("tail\r\n");
            assertTrue(rig.view.snapshot().text().contains("tail"));
            assertEquals(axis.maxScrollExtent(), axis.offset());
        }
    }

    /// The guest receives only confirmed IME bytes. Pointer and paste reporting follow the current modes.
    @Test void imeAndReports() {
        try (var rig = new Rig(true)) {
            var view = rig.view;
            rig.output("\033[2;4H\033[?1004h\033[?2004h\033[?1000h\033[?1006h");
            rig.click(3, 1, 0);
            assertEquals(new Rect(3 * view.cellWidth(), view.cellHeight(), view.cellWidth(), view.cellHeight()),
                    view.imeAnchor().caretLogical());
            assertEquals("\033[I\033[<0;4;2M\033[<0;4;2m", rig.guest.input.toString(UTF_8));
            rig.guest.input.reset();
            view.applyIMEEvent(new IMEEvent(IMEEventKind.UPDATE_PREEDIT, "ni", -1, -1, List.of(), 2, 2));
            rig.window.commit();
            assertTrue(view.hasPreedit());
            assertEquals(0, rig.guest.input.size());
            view.applyIMEEvent(new IMEEvent(IMEEventKind.COMMIT, "\u4F60", -1, -1, List.of(), 1, 1));
            assertFalse(view.hasPreedit());
            view.pasteText("abc");
            assertEquals("\u4F60\033[200~abc\033[201~", rig.guest.input.toString(UTF_8));
        }
    }

    /// Blink samples are entirely presenter-driven. Blur and reduced motion leave no active tracks.
    @Test void independentCursor() {
        for (boolean reduced : new boolean[]{false, true}) {
            try (var rig = new Rig(reduced)) {
                rig.output("\033[2J\033[H\033[1 q");
                rig.view.requestFocus();
                rig.window.commit();
                rig.host.drainPending();
                assertEquals(!reduced, Objects.requireNonNull(rig.ui.lastScene()).compositionTracks().tracks()
                        .stream().anyMatch(MotionOpacityTrack.class::isInstance));
                long version = rig.ui.commitVersion();
                int initial = rig.channels(2, 2);
                rig.surface.resetWakeupCount();
                rig.time.addAndGet(500_000_000);
                rig.host.drainPending();
                assertEquals(version, rig.ui.commitVersion());
                assertEquals(0, rig.ui.activeTickers());
                if (reduced) assertEquals(0, rig.surface.wakeupCount());
                else assertNotEquals(initial, rig.channels(2, 2));
                rig.ui.focusManager().clearFocus();
                rig.window.commit();
                rig.host.drainPending();
                assertFalse(Objects.requireNonNull(rig.ui.lastScene()).hasCompositionTracks());
                rig.surface.resetWakeupCount();
                rig.time.addAndGet(1_000_000_000);
                rig.host.drainPending();
                assertEquals(0, rig.surface.wakeupCount());
            }
        }
    }
}
