package org.glavo.oruto.platform.web.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.internal.protocol.JsonCodec;
import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.ime.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Real loopback wire tests without opening external applications.
@NotNullByDefault
class WebPlatformUtilitiesTest {
    /// Desktop, clipboard watch and input state controls.
    @Test void controls() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(240, 160), false, true))) {
            var desktop = Objects.requireNonNull(host.queryCapability(DesktopLaunchCapability.class));
            var clipboard = Objects.requireNonNull(host.queryCapability(ClipboardCapability.class));
            var ime = Objects.requireNonNull(window.queryCapability(ImeInputCapability.class));
            var uri = URI.create("https://example.org/docs");
            assertFalse(desktop.openUri(uri).join());
            assertFalse(desktop.openPath(Path.of(".")).join());
            assertThrows(IllegalArgumentException.class, () -> desktop.openUri(URI.create("javascript:a")));
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    assertTrue(call(host, () -> desktop.openUri(uri)).join());
                    assertEquals(uri.toString(), ((Map<?, ?>) JsonCodec.parse(tab.await("open_uri"))).get("uri"));
                    var changes = new CountDownLatch(2);
                    host.eventLoop().post(() -> {
                        clipboard.setChangeListener(changes::countDown);
                        clipboard.write(DataTransfer.ofText("Hello"));
                    });
                    tab.await("clipboard_watch");
                    tab.await("clipboard_write");
                    tab.send("{\"type\":\"clipboard_changed\"}");
                    assertTrue(changes.await(5, TimeUnit.SECONDS));
                    host.eventLoop().post(() -> {
                        clipboard.setChangeListener(null);
                        ime.setActive(true, ImeInputOptions.of(ImeInputMode.SEARCH).withMultiline(true).withAutocorrect(false));
                    });
                    assertEquals(false, ((Map<?, ?>) JsonCodec.parse(tab.await("clipboard_watch"))).get("enabled"));
                    var state = (Map<?, ?>) JsonCodec.parse(tab.await("ime_state"));
                    assertEquals("SEARCH", state.get("mode"));
                    assertEquals(true, state.get("multiline"));
                    assertEquals(false, state.get("autocorrect"));
                    assertEquals(true, state.get("autocapitalize"));
                } catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
            });
        }
    }
}
