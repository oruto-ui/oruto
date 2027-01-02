package org.glavo.oruto.platform.web.tests;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.platform.web.WebServerConfig;
import org.glavo.oruto.platform.web.internal.protocol.JSONCodec;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises browser desktop capabilities over an authenticated loopback connection.
@NotNullByDefault
final class WebDesktopCapabilitiesTest {
    /// Window with a small retained canvas.
    private static WindowSurface window(WebPlatformHost host) {
        return host.createWindow(new WindowDescriptor("Desktop", new Size(20, 20), true, true));
    }

    /// Reads the next control of a given type.
    private static @Unmodifiable Map<?, ?> message(WebProbe tab, String type) {
        return (Map<?, ?>) JSONCodec.parse(tab.await(type));
    }

    /// Presents a fresh frame with an empty damage hint.
    private static void paint(SoftwarePresentCapability frames) {
        try (var frame = Objects.requireNonNull(frames.acquireFrame(20, 20))) {
            frame.pixels().fill((byte) 255);
            frame.present(IntRect.EMPTY);
        }
    }

    /// Only changed cursor and appearance states are sent. Rejoining requires a new baseline.
    @Test void appearanceCursorAndHibernation() {
        try (var host = new WebPlatformHost(); var window = window(host)) {
            var style = Objects.requireNonNull(host.queryCapability(SystemAppearanceCapability.class));
            var cursor = Objects.requireNonNull(window.queryCapability(CursorCapability.class));
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            var changes = new AtomicInteger();
            style.setListener(value -> {
                assertTrue(host.eventLoop().isPlatformThread());
                changes.incrementAndGet();
            });
            paint(frames);
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    assertEquals("default", message(tab, "cursor").get("cursor"));
                    assertEquals(1, tab.tile()[25]);
                    host.eventLoop().post(() -> {
                        cursor.setCursor(CursorShape.POINTER);
                        cursor.setCursor(CursorShape.POINTER);
                        cursor.setCursor(CursorShape.RESIZE_EW);
                    });
                    assertEquals("pointer", message(tab, "cursor").get("cursor"));
                    assertEquals("ew-resize", message(tab, "cursor").get("cursor"));
                    for (int i = 0; i < 2; i++) tab.send("""
                            {"type":"appearance","colorScheme":"DARK","highContrast":true,"reducedMotion":true}
                            """);
                    until(host, () -> changes.get() == 1);
                    var displayCaps = Objects.requireNonNull(window.queryCapability(DisplayTopologyCapability.class));
                    tab.send("""
                            {"type":"display_caps","colorGamut":"p3","dynamicRange":"high","hdrHeadroom":2.5}
                            """);
                    until(host, () -> displayCaps.displays().getFirst().capabilities().hdrHeadroom() == 2.5f);
                    assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB,
                            displayCaps.displays().getFirst().capabilities().colorSpace());
                }
                until(host, () -> window.lifecycleState() == SurfaceLifecycleState.HIBERNATED);
                assertNull(frames.acquireFrame(20, 20));
                assertEquals(new SystemAppearance(ColorScheme.DARK, true, true, null, 1.0f, true, false),
                        call(host, style::currentAppearance));
                assertEquals(1, changes.get());
                try (var tab = new WebProbe(host)) {
                    assertEquals("ew-resize", message(tab, "cursor").get("cursor"));
                    until(host, () -> window.lifecycleState() == SurfaceLifecycleState.ACTIVE);
                    paint(frames);
                    assertEquals(1, tab.tile()[25]);
                }
            });
        }
    }

    /// Private paths, byte limits, download scope, cancellation and cleanup.
    @Test void dropsAndPicker() throws IOException {
        var staged = new AtomicReference<Path>();
        try (var host = new WebPlatformHost(WebServerConfig.builder().maxUploadBytes(4).build());
             var window = window(host)) {
            var dialogs = Objects.requireNonNull(host.queryCapability(FileDialogCapability.class));
            var downloads = Objects.requireNonNull(host.queryCapability(FileDownloadCapability.class));
            var request = FileDialogRequest.open("Open", new FileFilter("Text", List.of("txt")));
            assertTrue(dialogs.showFileDialog(window, request).join().isEmpty());
            var text = new AtomicReference<String>();
            Objects.requireNonNull(window.queryCapability(DropTargetCapability.class)).setDropHandler(event -> {
                assertTrue(host.eventLoop().isPlatformThread());
                if (event.data().hasMime(DataTransfer.TEXT_URI_LIST)) {
                    var bytes = Objects.requireNonNull(event.data().getBytes(DataTransfer.TEXT_URI_LIST));
                    staged.set(Path.of(URI.create(new String(bytes, StandardCharsets.UTF_8).strip())));
                } else text.set(event.data().getText());
                return DropEffect.COPY;
            });
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    tab.send("""
                            {"type":"drop","text":"test"}
                            """);
                    until(host, () -> "test".equals(text.get()));
                    tab.send("""
                            {"type":"drop","files":[{"name":"../../evil.txt","dataBase64":"YQ=="}]}
                            """);
                    until(host, () -> staged.get() != null);
                    assertTrue(staged.get().getParent().getFileName().toString().startsWith("oruto-web-uploads-"));
                    assertTrue(staged.get().getFileName().toString().endsWith("evil.txt"));
                    assertEquals("a", Files.readString(staged.get()));
                    for (String payload : List.of("YQ==", "MTIzNDU=", "")) {
                        var reply = call(host, () -> dialogs.showFileDialog(window, request));
                        var open = message(tab, "file_dialog_open");
                        assertEquals(".txt", open.get("accept"));
                        tab.send("""
                                {"type":"file_dialog_result","requestId":%s,"cancelled":%s,
                                "files":[{"name":"demo.txt","dataBase64":"%s"}]}
                                """.formatted(open.get("requestId"), payload.isEmpty(), payload));
                        var files = reply.orTimeout(5, TimeUnit.SECONDS).join();
                        if ("YQ==".equals(payload)) assertEquals("a", Files.readString(files.getFirst()));
                        else assertTrue(files.isEmpty());
                    }
                    var save = FileDialogRequest.save("Save", "test.txt");
                    var path = call(host, () -> dialogs.showFileDialog(window, save)).join().getFirst();
                    Files.writeString(path, "a");
                    call(host, () -> {
                        assertThrows(IllegalArgumentException.class, () -> downloads.download(staged.get()));
                        downloads.download(path);
                        return true;
                    });
                    assertEquals("YQ==", message(tab, "file_download").get("dataBase64"));
                    var pending = call(host, () -> dialogs.showFileDialog(window, request));
                    tab.await("file_dialog_open");
                    tab.abort();
                    assertTrue(pending.orTimeout(5, TimeUnit.SECONDS).join().isEmpty());
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
            });
        }
        assertFalse(Files.exists(staged.get().getParent()));
    }

    /// Round trips DOM pointer samples and confirmed browser controls.
    @Test void browserControls() {
        try (var host = new WebPlatformHost(); var window = window(host)) {
            var lock = Objects.requireNonNull(window.queryCapability(PointerLockCapability.class));
            var state = Objects.requireNonNull(window.queryCapability(WindowStateCapability.class));
            var power = Objects.requireNonNull(host.queryCapability(WakeLockCapability.class));
            var sample = new AtomicReference<HostPointerEvent>();
            window.setEventListener(new SurfaceEventListener() {
                /// Records the latest decoded sample.
                @Override public void onPointerEvent(HostPointerEvent event) { sample.set(event); }
            });
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("cursor");
                    tab.send("""
                            {"type":"pointer","kind":"PEN","action":"MOVE","buttonsMask":32,"pressure":0.625,
                             "tiltX":45,"tiltY":-30,"twist":180,"movementX":3.5,"movementY":-2}
                            """);
                    until(host, () -> sample.get() != null);
                    var event = sample.get();
                    assertEquals(HostStylusTool.ERASER, event.stylusTool());
                    assertEquals(0.625f, event.pressure());
                    assertEquals((float) (Math.PI / 4), event.tiltXRadians());
                    assertEquals((float) (-Math.PI / 6), event.tiltYRadians());
                    assertEquals((float) Math.PI, event.twistRadians());
                    assertEquals(3.5f, event.relativeDeltaX());
                    assertEquals(-2, event.relativeDeltaY());
                    host.eventLoop().post(() -> {
                        assertTrue(lock.setPointerLocked(true));
                        assertFalse(lock.isPointerLocked());
                        state.setWindowState(WindowState.FULLSCREEN);
                        try (var lease = power.acquire(WakeLockKind.DISPLAY, "Playback")) {
                            assertTrue(lease.isActive());
                        }
                    });
                    assertEquals(true, message(tab, "pointer_lock").get("enabled"));
                    assertEquals(true, message(tab, "fullscreen").get("enabled"));
                    assertEquals(true, message(tab, "wake_lock").get("enabled"));
                    assertEquals(false, message(tab, "wake_lock").get("enabled"));
                    tab.send("{\"type\":\"pointer_lock_change\",\"locked\":true}");
                    tab.send("{\"type\":\"fullscreen_change\",\"fullscreen\":true}");
                    until(host, () -> lock.isPointerLocked() && state.windowState() == WindowState.FULLSCREEN);
                    tab.send("{\"type\":\"pointer_lock_change\",\"locked\":false}");
                    tab.send("{\"type\":\"fullscreen_change\",\"fullscreen\":false}");
                    until(host, () -> !lock.isPointerLocked() && state.windowState() == WindowState.NORMAL);
                }
            });
        }
    }
}
