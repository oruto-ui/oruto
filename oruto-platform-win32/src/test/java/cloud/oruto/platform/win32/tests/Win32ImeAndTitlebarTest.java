package cloud.oruto.platform.win32.tests;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.platform.win32.internal.Win32Ime;
import cloud.oruto.platform.win32.internal.WindowFrame;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.ime.*;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Exercises the hidden window's actual non-client and composition message paths.
@NotNullByDefault
final class Win32ImeAndTitlebarTest {
    /// Client size independent of monitor DPI.
    private static final WindowDescriptor WINDOW = new WindowDescriptor("Hidden", new Size(420, 180), true, true);

    /// All caption buttons, resize edges and transparency are tested with physical screen coordinates.
    @Test
    void nonClient() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost(); var surface = host.createWindow(WINDOW)) {
            long hwnd = requireNonNull(surface.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var frame = (WindowFrame) requireNonNull(surface.queryCapability(TitlebarCapability.class));
            var overlay = requireNonNull(surface.queryCapability(OverlayCapability.class));
            assertEquals(TitlebarMode.SYSTEM, frame.titlebarMode());
            frame.setTitlebarMode(TitlebarMode.MERGED);
            assertFalse(frame.captionControlsInset().isEmpty());
            frame.setHitTestHandler((x, y) -> y > 50 ? NonClientHitRegion.CLIENT
                    : x < 90 ? NonClientHitRegion.DRAG_AREA
                    : x < 190 ? NonClientHitRegion.MINIMIZE_BUTTON
                    : x < 290 ? NonClientHitRegion.MAXIMIZE_BUTTON : NonClientHitRegion.CLOSE_BUTTON);
            assertEquals(13, host.sendMessage(hwnd, 0x84, 0, frame.screenPoint(1, 1)));
            assertEquals(2, host.sendMessage(hwnd, 0x84, 0, frame.screenPoint(50, 30)));
            assertEquals(8, host.sendMessage(hwnd, 0x84, 0, frame.screenPoint(150, 30)));
            assertEquals(9, host.sendMessage(hwnd, 0x84, 0, frame.screenPoint(250, 30)));
            assertEquals(20, host.sendMessage(hwnd, 0x84, 0, frame.screenPoint(350, 30)));
            long client = frame.screenPoint(150, 80);
            assertEquals(1, host.sendMessage(hwnd, 0x84, 0, client));
            overlay.setAlwaysOnTop(true);
            overlay.setAlwaysOnTop(false);
            overlay.setClickThrough(true);
            assertEquals(-1, host.sendMessage(hwnd, 0x84, 0, client));
            overlay.setInputRegions(List.of(new Rect(120, 60, 60, 40)));
            assertEquals(-1, host.sendMessage(hwnd, 0x84, 0, frame.screenPoint(1, 1)));
            assertEquals(1, host.sendMessage(hwnd, 0x84, 0, client));
            overlay.setInputRegions(null);
            assertEquals(-1, host.sendMessage(hwnd, 0x84, 0, client));
            overlay.setClickThrough(false);
            frame.setTitlebarMode(TitlebarMode.SYSTEM);
        }
    }

    /// Supplies IMM attributes without depending on an installed user language pack.
    @Test
    void composition() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var failures = new ArrayList<Throwable>();
        try (var host = new Win32PlatformHost(); var window = host.createWindow(WINDOW)) {
            host.setUncaughtUpcallHandler(failures::add);
            long hwnd = requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var ime = (Win32Ime) requireNonNull(window.queryCapability(ImeInputCapability.class));
            var caret = new Rect(30, 20, 1, 14);
            ime.setActive(true, ImeInputMode.TEXT);
            ime.updateAnchor(new ImeAnchor(caret, caret, ImeTextOrientation.HORIZONTAL));
            var events = new ArrayList<ImeEvent>();
            ime.setListener(events::add);
            host.sendMessage(hwnd, 0x10D, 0, 0);
            ime.updatePreedit("abc", new byte[]{0, 3, 1}, 1);
            assertTrue(events.getLast().clauses().get(1).targetClause());
            assertEquals(1, events.getLast().selectionStartUtf16());
            ime.cancelComposition();
            assertEquals(ImeEventKind.CANCEL, events.getLast().kind());
            ime.setActive(true, ImeInputMode.PASSWORD);
            int count = events.size();
            host.sendMessage(hwnd, 0x10D, 0, 0);
            ime.updatePreedit("x", new byte[]{1}, 1);
            assertEquals(count, events.size());
            ime.setListener(null);

            var ui = new UiRuntime();
            var submits = new AtomicInteger();
            var field = TextInput.create().onSubmit(submits::incrementAndGet);
            try (var session = new WindowHostSession(host, window, ui, (surface, scene, damage) -> true,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                session.mount(field);
                ui.runEventBatch(() -> assertTrue(ui.focusManager().requestFocus(new FocusTarget(field, null), true)));
                session.commit();
                host.sendMessage(hwnd, 0x10D, 0, 0);
                ime.updatePreedit("\u4E2D", new byte[]{1}, 1);
                assertTrue(field.hasPreedit());
                host.sendMessage(hwnd, 0x102, 'a', 1);
                assertEquals("", field.text());
                host.sendMessage(hwnd, 0x100, 13, 1);
                assertEquals(0, submits.get());
                host.sendMessage(hwnd, 0x10E, 0, 0);
                assertEquals("\u4E2D", field.text());
                host.sendMessage(hwnd, 0x100, 13, 1);
                assertEquals(1, submits.get());
                // Standalone GCS_RESULTSTR without active composition must not lock WM_CHAR delivery.
                host.sendMessage(hwnd, 0x10F, 0, 0x800);
                host.sendMessage(hwnd, 0x102, 'z', 1);
                assertEquals("\u4E2Dz", field.text());
            }
        }
        assertTrue(failures.isEmpty(), failures::toString);
    }
}
