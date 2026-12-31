package org.glavo.oruto.terminal.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.terminal.*;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.tui.*;
import org.glavo.oruto.tui.spi.*;
import org.glavo.oruto.tui.theme.TUIThemes;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end nested application over the real TUI presenter and terminal reader.
@NotNullByDefault
final class OrutoTUIInsideTerminalViewTest {
    /// Adapts the guest-facing endpoint to the TUI event pump.
    @NotNullByDefault
    private record Guest(InMemoryTerminalPipe endpoint, TerminalSize size) implements TerminalTransport {
        /// The emulator accepts all RGB colors.
        @Override public TerminalColorProfile colorProfile() { return TerminalColorProfile.TRUECOLOR; }
        /// The endpoint supports input reporting.
        @Override public boolean isInteractiveTty() { return true; }
        /// Pipe bytes are already raw.
        @Override public void enterRawMode() {}
        /// No host mode to restore.
        @Override public void exitRawMode() {}
        /// Reads host keyboard and pointer reports.
        @Override public int read(byte[] buffer, int offset, int length, int timeout) throws IOException {
            return endpoint.read(buffer, offset, length, timeout);
        }
        /// Delivers ANSI frames to the terminal.
        @Override public void write(byte[] bytes, int offset, int length) throws IOException {
            endpoint.write(bytes, offset, length);
        }
        /// The test pump always polls.
        @Override public void wakeup() {}
        /// Closes the guest side.
        @Override public void close() { endpoint.close(); }
    }

    /// A click on the emulator's visible text reaches the original Oruto control through SGR mouse bytes.
    @Test @Timeout(10) void nestedButton() throws Exception {
        var pipe = InMemoryTerminalPipe.pair();
        var guest = new Guest(pipe.guest(), new TerminalSize(80, 24));
        var id = new FontResourceId(1);
        var fonts = FontFallbackChain.of(new FontEntry(id, TUIFont.defaultFace()));
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(ResourceKey.of(id), () -> {});
        tracker.pin(ResourceKey.of(id));
        var clicks = new AtomicInteger();
        try (var terminal = new TerminalSession(pipe.host());
             var platform = HeadlessTestPlatform.create(new Size(640, 384), 1, Color.BLACK);
             var host = new TUIPlatformHost(guest)) {
            var view = TerminalWidget.of(terminal);
            platform.mount(view);
            var window = host.createWindow(new WindowDescriptor("Nested", TUIMetrics.logicalSize(guest.size()), true, false));
            try (var nested = new WindowHostSession(host, window, new UIRuntime(), new TUISurfacePresenter(guest),
                    tracker, RenderThreadingMode.INLINE)) {
                var theme = TUIThemes.dark();
                var root = ColumnWidget.create().style(s -> s.fontSize(TUIMetrics.CELL_HEIGHT_PX))
                        .children(ActionButtonWidget.of("Submit", clicks::incrementAndGet));
                nested.mount(root, theme.environment().with(TextWidget.FONTS, fonts));
                long limit = System.nanoTime() + 3_000_000_000L;
                while (!view.snapshot().text().contains("Submit") && System.nanoTime() < limit) {
                    Thread.sleep(1);
                    platform.commit();
                }
                var screen = view.snapshot();
                assertTrue(screen.alternate() && screen.sgrMouse(), screen.text());
                int x = -1, y = -1;
                for (int row = 0; row < screen.rows(); row++) {
                    var text = new StringBuilder();
                    for (int col = 0; col < screen.columns(); col++) text.append(screen.grapheme(col, row));
                    x = text.indexOf("Submit");
                    if (x >= 0) {
                        y = row;
                        break;
                    }
                }
                assertTrue(x >= 0, screen.text());
                platform.click((x + .5f) * view.cellWidth(), (y + .5f) * view.cellHeight());
                for (int i = 0; i < 4 && clicks.get() == 0; i++) host.pumpOnce(0);
                assertEquals(1, clicks.get());
            }
        }
    }
}
