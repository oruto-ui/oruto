package org.glavo.oruto.tui.widgets.tests;

import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.HostPointerAction;
import org.glavo.oruto.spi.surface.HostPointerEvent;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.tui.ANSICellDiffer;
import org.glavo.oruto.tui.CellBuffer;
import org.glavo.oruto.tui.InMemoryTerminalTransport;
import org.glavo.oruto.tui.TUIFont;
import org.glavo.oruto.tui.TUIMetrics;
import org.glavo.oruto.tui.TUIPlatformHost;
import org.glavo.oruto.tui.TUIPlatformHostProvider;
import org.glavo.oruto.tui.spi.TerminalTransportProvider;
import org.glavo.oruto.tui.TUISceneRenderer;
import org.glavo.oruto.tui.TUISurfacePresenter;
import org.glavo.oruto.tui.VTInputParser;
import org.glavo.oruto.tui.spi.TerminalColorProfile;
import org.glavo.oruto.tui.theme.TUIThemes;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit and end-to-end virtual terminal tests covering Slice 41A invariants.
@NotNullByDefault
public class TUI41ATest {
    /// Named test transport with no dependency on the system console.
    @NotNullByDefault
    public static final class MemoryProvider implements TerminalTransportProvider {
        /// Explicit selection name.
        @Override public String id() { return "memory"; }
        /// Lowest automatic priority.
        @Override public int priority() { return -1; }
        /// No system requirements.
        @Override public boolean isSupported() { return true; }
        /// Opens an isolated terminal.
        @Override public InMemoryTerminalTransport open() { return new InMemoryTerminalTransport(80, 24); }
    }

    /// An explicit transport never silently falls through to standard streams.
    @Test void transportSelection() {
        var provider = new TUIPlatformHostProvider();
        try (var host = provider.create(Map.of("tui.transport", "memory"))) {
            assertInstanceOf(InMemoryTerminalTransport.class, ((TUIPlatformHost) host).transport());
        }
        var error = assertThrows(IllegalStateException.class,
                () -> provider.create(Map.of("tui.transport", "unknown")));
        assertTrue(error.getMessage().contains("unknown"));
    }

    /// Verifies synchronized delta diffs, zero-byte idle repeats, color downgrades, and wide CJK cleanup.
    @Test
    void ansiDiffColorDowngradesAndWideCjk() {
        var buf = new CellBuffer(20, 5);
        buf.clear(0xEEEEEE, 0x101820);
        buf.putText(0, 0, "[ Save ]", 0xFFFFFF, 0x1D4ED8, CellBuffer.ATTR_BOLD);

        var differ = new ANSICellDiffer(20, 5, TerminalColorProfile.TRUECOLOR);
        byte[] first = differ.diff(buf);
        String firstStr = new String(first, StandardCharsets.UTF_8);
        assertTrue(firstStr.startsWith("\u001b[?2026h"));
        assertTrue(firstStr.endsWith("\u001b[?2026l"));
        assertTrue(firstStr.contains("38;2;255;255;255"));

        // Identical second frame emits zero bytes.
        assertEquals(0, differ.diff(buf).length);

        // Mutating one label emits only the changed cells ('D', 'o', 'n'; 'e' is unchanged).
        buf.putText(0, 0, "[ Done ]", 0xFFFFFF, 0x1D4ED8, CellBuffer.ATTR_BOLD);
        String delta = new String(differ.diff(buf), StandardCharsets.UTF_8);
        assertTrue(delta.startsWith("\u001b[?2026h"));
        assertTrue(delta.endsWith("\u001b[?2026l"));
        var diffScreen = new VirtualAnsiScreen(20, 5);
        diffScreen.feed(firstStr);
        assertNotNull(diffScreen.find("[ Save ]"));
        diffScreen.feed(delta);
        assertNotNull(diffScreen.find("[ Done ]"));
        assertTrue(delta.length() < firstStr.length(), "Expected incremental delta smaller than full frame");

        // Color profile downgrades and NO_COLOR detection.
        assertEquals(TerminalColorProfile.MONOCHROME, TerminalColorProfile.detectFrom(Map.of("NO_COLOR", "1")));
        assertEquals(TerminalColorProfile.TRUECOLOR, TerminalColorProfile.detectFrom(Map.of("COLORTERM", "truecolor")));
        assertEquals(TerminalColorProfile.ANSI_256, TerminalColorProfile.detectFrom(Map.of("TERM", "xterm-256color")));

        String ansi256 = new String(new ANSICellDiffer(20, 5, TerminalColorProfile.ANSI_256).diff(buf), StandardCharsets.UTF_8);
        assertTrue(ansi256.contains("38;5;"));
        String ansi16 = new String(new ANSICellDiffer(20, 5, TerminalColorProfile.ANSI_16).diff(buf), StandardCharsets.UTF_8);
        assertFalse(ansi16.contains("38;2;"));
        assertFalse(ansi16.contains("38;5;"));
        String mono = new String(new ANSICellDiffer(20, 5, TerminalColorProfile.MONOCHROME).diff(buf), StandardCharsets.UTF_8);
        assertFalse(mono.contains("38;"));
        assertFalse(mono.contains("48;"));
        assertTrue(mono.contains("[1m") || mono.contains(";1m") || mono.contains("[0;1m"));

        // Wide CJK characters occupy 2 cells and overwriting one half clears the orphaned partner cleanly.
        var cjk = new CellBuffer(12, 2);
        cjk.putText(0, 0, "中文按钮", 0xFFFFFF, 0x000000, 0);
        assertEquals('中', cjk.codepoint(0, 0));
        assertEquals(CellBuffer.WIDTH_WIDE, cjk.widthKind(0, 0));
        assertEquals(CellBuffer.WIDTH_CONT, cjk.widthKind(1, 0));
        assertEquals('文', cjk.codepoint(2, 0));
        // Overwrite trailing half of '中' (column 1): column 0 must become space.
        cjk.putChar(1, 0, 'X', 0xFFFFFF, 0x000000, 0);
        assertEquals(' ', cjk.codepoint(0, 0));
        assertEquals(CellBuffer.WIDTH_NORMAL, cjk.widthKind(0, 0));
        assertEquals('X', cjk.codepoint(1, 0));
        // Overwrite leading half of '文' (column 2): column 3 must become space.
        cjk.putChar(2, 0, 'Y', 0xFFFFFF, 0x000000, 0);
        assertEquals('Y', cjk.codepoint(2, 0));
        assertEquals(' ', cjk.codepoint(3, 0));
        assertEquals(CellBuffer.WIDTH_NORMAL, cjk.widthKind(3, 0));
    }

    /// Verifies streaming VT/UTF-8, ESC disambiguation, BackTab, Ctrl+K, CSI-u, SGR 1006 mouse, and bracketed paste.
    @Test
    void vtInputParserSequences() {
        var keys = new ArrayList<HostKeyEvent>();
        var pointers = new ArrayList<HostPointerEvent>();
        var pastes = new ArrayList<String>();
        var focuses = new ArrayList<Boolean>();
        var parser = new VTInputParser(new VTInputParser.Listener() {
            @Override public void onKey(HostKeyEvent event) { keys.add(event); }
            @Override public void onPointer(HostPointerEvent event) { pointers.add(event); }
            @Override public void onPaste(String text, long timestampNanos) { pastes.add(text); }
            @Override public void onFocusChanged(boolean focused) { focuses.add(focused); }
        });

        // Chunked UTF-8 CJK character "中" (E4 B8 AD).
        byte[] zhong = "中".getBytes(StandardCharsets.UTF_8);
        parser.feed(zhong, 0, 1, 1);
        assertTrue(keys.isEmpty());
        parser.feed(zhong, 1, 2, 2);
        assertEquals("中", keys.getLast().text());

        // Standalone ESC requires timeout flush.
        parser.feed(new byte[]{0x1B}, 0, 1, 3);
        assertTrue(parser.hasPendingEscape());
        parser.flushPendingEscape(4);
        assertEquals(27, keys.getLast().virtualKeyCode());

        // Arrow UP, Shift+Tab, Ctrl+K, CSI-u Enter with Ctrl.
        byte[] seq = "\u001b[A\u001b[Z\u000b\u001b[13;5u".getBytes(StandardCharsets.UTF_8);
        parser.feed(seq, 0, seq.length, 5);
        int n = keys.size();
        assertEquals(38, keys.get(n - 4).virtualKeyCode()); // UP
        assertEquals(9, keys.get(n - 3).virtualKeyCode());  // BackTab
        assertEquals(VTInputParser.MOD_SHIFT, keys.get(n - 3).modifiersMask());
        assertEquals('K', keys.get(n - 2).virtualKeyCode()); // Ctrl+K
        assertEquals(VTInputParser.MOD_CTRL, keys.get(n - 2).modifiersMask());
        assertEquals(13, keys.get(n - 1).virtualKeyCode());  // CSI-u Ctrl+Enter
        assertEquals(VTInputParser.MOD_CTRL, keys.get(n - 1).modifiersMask());

        // SGR 1006 mouse press, drag, release, wheel.
        byte[] mouse = "\u001b[<0;10;5M\u001b[<32;11;5M\u001b[<0;11;5m\u001b[<64;11;5M".getBytes(StandardCharsets.UTF_8);
        parser.feed(mouse, 0, mouse.length, 6);
        assertEquals(4, pointers.size());
        assertEquals(HostPointerAction.DOWN, pointers.get(0).action());
        assertEquals(TUIMetrics.vtColumnToLogicalX(10), pointers.get(0).logicalX());
        assertEquals(TUIMetrics.vtRowToLogicalY(5), pointers.get(0).logicalY());
        assertEquals(HostPointerAction.MOVE, pointers.get(1).action());
        assertEquals(HostPointerAction.UP, pointers.get(2).action());
        assertEquals(HostPointerAction.SCROLL, pointers.get(3).action());
        assertTrue(pointers.get(3).scrollDeltaY() < 0f);
        assertEquals(HostScrollSource.WHEEL, pointers.get(3).scrollSource());
        assertEquals(HostScrollPhase.NONE, pointers.get(3).scrollPhase());
        assertFalse(pointers.get(3).preciseScroll());
        assertFalse(pointers.get(3).momentumScroll());

        // Bracketed paste and focus events.
        byte[] extra = "\u001b[200~hello\nworld\u001b[201~\u001b[I\u001b[O".getBytes(StandardCharsets.UTF_8);
        parser.feed(extra, 0, extra.length, 7);
        assertEquals(List.of("hello\nworld"), pastes);
        assertEquals(List.of(Boolean.TRUE, Boolean.FALSE), focuses);
    }

    /// Verifies Box-Drawing perimeter rendering, T-junction merging, and Braille sub-cell path output.
    @Test
    void sceneRendererBoxDrawingAndBraillePath() {
        var dl = DisplayList.record(canvas -> {
            // Two adjacent rounded/square boxes producing a merged T-junction on the shared edge.
            canvas.strokeRoundedRect(RoundedRect.of(0, 0, 80, 64, 4), 1, Brush.solid(Color.WHITE));
            canvas.strokeRoundedRect(RoundedRect.of(0, 48, 80, 64, 0), 1, Brush.solid(Color.WHITE));
            // Diagonal curved path rendered in Braille characters (U+2800..U+28FF).
            var pathBuilder = Path.builder();
            pathBuilder.moveTo(96, 80);
            pathBuilder.quadTo(140, 10, 192, 80);
            canvas.strokePath(pathBuilder.build(), Stroke.width(1.5f), Brush.solid(Color.srgb(0.2f, 0.9f, 0.4f)));
        });
        var scene = Scene.of(1, new Size(240, 160), 1f, Color.BLACK,
                new DisplayListNode(1, new Point(0, 0), dl));
        var buf = new CellBuffer(30, 10);
        new TUISceneRenderer().render(scene, buf);

        assertEquals('╭', buf.codepoint(0, 0));
        assertEquals('╮', buf.codepoint(9, 0));
        assertEquals('├', buf.codepoint(0, 3));
        assertEquals('┤', buf.codepoint(9, 3));
        assertEquals('└', buf.codepoint(0, 6));
        assertEquals('┘', buf.codepoint(9, 6));

        int brailleCount = 0;
        for (int r = 0; r < buf.rows(); r++) {
            for (int c = 11; c < buf.columns(); c++) {
                int cp = buf.codepoint(c, r);
                if (cp >= 0x2800 && cp <= 0x28FF) brailleCount++;
            }
        }
        assertTrue(brailleCount >= 5, "Expected Braille path cells, found " + brailleCount);
    }

    /// Runs a complete interactive Oruto widget tree end-to-end over {@link InMemoryTerminalTransport}.
    @Test
    void endToEndInteractiveTUIApp() {
        var transport = new InMemoryTerminalTransport(80, 24);
        var screen = new VirtualAnsiScreen(80, 24);
        var fontId = new FontResourceId(1L);
        var fontChain = FontFallbackChain.of(new FontEntry(fontId, TUIFont.defaultFace()));
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(ResourceKey.of(fontId), () -> {});
        tracker.pin(ResourceKey.of(fontId));
        var clicked = new AtomicInteger();
        var checked = new AtomicBoolean();
        var items = Signal.of(List.of("Log line alpha", "Log line beta"));

        try (var host = new TUIPlatformHost(transport)) {
            var window = host.createWindow(new WindowDescriptor(
                    "TUI Test", TUIMetrics.logicalSize(transport.size()), true, false));
            var presenter = new TUISurfacePresenter(transport);
            try (var session = new WindowHostSession(host, window, new UIRuntime(), presenter,
                    tracker, RenderThreadingMode.INLINE)) {
                assertTrue(transport.isRawMode());
                var theme = TUIThemes.dark();
                session.setBackgroundColor(theme.palette().canvas());

                var button = ActionButtonWidget.of("Submit", clicked::incrementAndGet);
                var checkbox = CheckboxWidget.of("Accept", CheckState.UNCHECKED)
                        .onChange(state -> checked.set(state == CheckState.CHECKED));
                var toggle = ToggleSwitchWidget.of("Sync", true);
                var progress = ProgressBarWidget.of(0.5f);
                var field = TextFieldWidget.of("hello");
                var list = FlexLayoutData.grow(1).applyTo(VirtualListWidget.of(
                        items, s -> s, (item, idx) -> TextWidget.bind(item::get), TUIMetrics.CELL_HEIGHT_PX));

                var root = ColumnWidget.create()
                        .style(s -> s.fontSize(TUIMetrics.CELL_HEIGHT_PX))
                        .children(button, checkbox, toggle, progress, field, list);
                var env = theme.environment()
                        .with(TextWidget.FONTS, fontChain);
                session.mount(root, env);
                assertEquals(theme.palette().textPrimary(), list.presented(StyleKey.FOREGROUND));

                String initialFrame = transport.lastFrameUTF8();
                screen.feed(initialFrame);
                assertTrue(screen.sawSyncStart() && screen.sawSyncEnd());
                assertNotNull(screen.find("[ Submit ]"), "Missing button:\n" + screen.fullText());
                assertNotNull(screen.find("[ ] Accept"), "Missing checkbox:\n" + screen.fullText());
                assertNotNull(screen.find("[ON ] Sync"), "Missing toggle:\n" + screen.fullText());
                assertNotNull(screen.find("50%"), "Missing progress:\n" + screen.fullText());
                assertNotNull(screen.find("Log line alpha"), "Missing virtual list item:\n" + screen.fullText());

                // Click checkbox via SGR 1006 mouse bytes at its real rendered screen row!
                int[] cbPos = screen.find("[ ] Accept");
                int col1 = cbPos[0] + 2;
                int row1 = cbPos[1] + 1;
                transport.injectInput("\u001b[<0;" + col1 + ";" + row1 + "M\u001b[<0;" + col1 + ";" + row1 + "m");
                host.pumpOnce(50);
                session.commit();
                screen.feed(transport.lastFrameUTF8());
                assertTrue(checked.get(), "Checkbox click did not toggle state");
                assertNotNull(screen.find("[x] Accept"), "Expected [x] Accept on screen:\n" + screen.fullText());

                // Focus button via Shift+Tab and press Enter.
                transport.injectInput("\u001b[Z\r");
                host.pumpOnce(50);
                session.commit();
                assertEquals(1, clicked.get(), "Expected button activation via Shift+Tab + Enter");

                // Resize terminal to 100x30 and verify metrics + full redraw.
                transport.resize(100, 30);
                host.pumpOnce(50);
                session.commit();
                assertEquals(100 * TUIMetrics.CELL_WIDTH_PX, window.metrics().logicalSize().width());
                assertEquals(30 * TUIMetrics.CELL_HEIGHT_PX, window.metrics().logicalSize().height());
                screen.resize(100, 30);
                screen.feed(transport.lastFrameUTF8());
                assertNotNull(screen.find("[ Submit ]"));
            }
        }

        // Verify guaranteed teardown restore sequence and raw mode exit.
        String allOut = transport.capturedUTF8();
        assertTrue(allOut.contains("\u001b[?1049l"), "Missing leave alternate screen sequence");
        assertTrue(allOut.contains("\u001b[?25h"), "Missing show cursor sequence");
        assertFalse(transport.isRawMode(), "Raw mode was not restored on close");
    }
}
