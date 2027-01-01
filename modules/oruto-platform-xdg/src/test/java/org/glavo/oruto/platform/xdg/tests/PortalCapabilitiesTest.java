package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.platform.xdg.internal.dbus.DBusMessage;
import org.glavo.oruto.platform.xdg.internal.dbus.DBusValue;
import org.glavo.oruto.platform.xdg.internal.portal.PortalAppearance;
import org.glavo.oruto.platform.xdg.internal.portal.PortalFileDialog;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.xdg.internal.dbus.DBusValue.*;
import static org.junit.jupiter.api.Assertions.*;

/// Portal clients exercised through a real, isolated Unix socket.
@NotNullByDefault
final class PortalCapabilitiesTest {
    /// Portal object path.
    private static final String DESKTOP = "/org/freedesktop/portal/desktop";
    /// Response interface.
    private static final String REQUEST = "org.freedesktop.portal.Request";

    /// Reads a FileChooser option by key.
    private static DBusValue option(DBusMessage call, String key) {
        return call.body().getLast().items().stream().filter(item -> key.equals(item.items().getFirst().text()))
                .findFirst().orElseThrow().items().getLast().unwrap();
    }

    /// Derives the public request handle from the client token.
    private static String handle(DBusMessage call) {
        return DESKTOP + "/request/1_42/" + option(call, "handle_token").text();
    }

    /// All four operations preserve UTF-8 paths, glob types and immediate responses.
    @Test void fileChooser() throws Exception {
        try (var bus = new MockBus(); var connection = bus.connect()) {
            var chooser = new PortalFileDialog(connection);
            var file = Path.of("sample \u03c0.txt").toAbsolutePath();
            var other = Path.of("second.md").toAbsolutePath();
            var filter = new FileFilter("Text", List.of("txt", "md"));
            for (var mode : FileDialogMode.values()) {
                var request = new FileDialogRequest(mode, "Choose", file.getParent(), "draft.txt", List.of(filter));
                var result = chooser.showFileDialog(null, request);
                var call = bus.take();
                assertEquals(mode == FileDialogMode.SAVE_FILE ? "SaveFile" : "OpenFile", call.member());
                assertEquals("org.freedesktop.portal.FileChooser", call.iface());
                assertEquals(DESKTOP, call.path());
                assertEquals(s("Choose"), call.body().get(1));
                assertEquals(y(0), option(call, "current_folder").items().getLast());
                assertEquals(array("(sa(us))", List.of(struct(s("Text"), array("(us)", List.of(
                        struct(u(0), s("*.txt")), struct(u(0), s("*.md"))))))), option(call, "filters"));
                switch (mode) {
                    case OPEN_MULTIPLE -> assertEquals(b(true), option(call, "multiple"));
                    case SELECT_DIRECTORY -> assertEquals(b(true), option(call, "directory"));
                    case SAVE_FILE -> assertEquals(s("draft.txt"), option(call, "current_name"));
                    case OPEN_FILE -> {}
                }
                var expected = mode == FileDialogMode.OPEN_MULTIPLE ? List.of(file, other) : List.of(file);
                var uris = array("s", expected.stream().map(path -> s(path.toUri().toASCIIString())).toList());
                var response = array("{sv}", List.of(entry(s("uris"), v(uris))));
                bus.signal(handle(call), REQUEST, "Response", u(0), response);
                bus.reply(call, o(handle(call)));
                assertEquals(expected, result.get(5, TimeUnit.SECONDS));
            }
        }
    }

    /// A cancelled request and an accepted request interrupted by disconnect both resolve empty.
    @Test void cancellation() throws Exception {
        CompletableFuture<@Unmodifiable List<Path>> remaining;
        try (var bus = new MockBus(); var connection = bus.connect()) {
            var chooser = new PortalFileDialog(connection);
            var first = chooser.showFileDialog(null, FileDialogRequest.open("One"));
            var second = chooser.showFileDialog(null, FileDialogRequest.open("Two"));
            var one = bus.take();
            var two = bus.take();
            assertNotEquals(handle(one), handle(two));
            bus.reply(one, o(handle(one)));
            bus.reply(two, o(handle(two)));
            var cancelled = one.body().get(1).text().equals("One") ? first : second;
            remaining = cancelled == first ? second : first;
            bus.signal(handle(one), REQUEST, "Response", u(1), array("{sv}", List.of()));
            assertEquals(List.of(), cancelled.get(5, TimeUnit.SECONDS));
            assertFalse(remaining.isDone());
        }
        assertEquals(List.of(), remaining.get(5, TimeUnit.SECONDS));
    }

    /// Legacy Read and live updates run on the event loop, with unchanged snapshots suppressed.
    @Test void appearance() throws Exception {
        try (var bus = new MockBus(); var connection = bus.connect()) {
            var tasks = new LinkedBlockingQueue<Runnable>();
            var appearance = new PortalAppearance(connection, tasks::add);
            var changes = new LinkedBlockingQueue<SystemAppearance>();
            var owner = Thread.currentThread();
            appearance.setListener(snapshot -> {
                assertSame(owner, Thread.currentThread());
                changes.add(snapshot);
            });
            assertEquals(SystemAppearance.DEFAULT, appearance.currentAppearance());
            for (int index = 0; index < 6; index++) {
                var read = bus.take();
                if ("org.freedesktop.DBus".equals(read.iface()) && "GetNameOwner".equals(read.member())) {
                    bus.reply(read, s(":1.7"));
                    index--;
                    continue;
                }
                assertEquals("org.freedesktop.portal.Settings", read.iface());
                String key = read.body().getLast().text();
                if ("Read".equals(read.member())) {
                    assertEquals("contrast", key);
                    bus.reply(read, v(v(u(1))));
                } else {
                    assertEquals("ReadOne", read.member());
                    switch (key) {
                        case "contrast" -> bus.error(read, "org.freedesktop.DBus.Error.UnknownMethod");
                        case "color-scheme" -> bus.reply(read, v(u(1)));
                        case "accent-color" -> bus.reply(read, v(struct(d(0.25), d(0.5), d(0.75))));
                        case "enable-animations" -> bus.reply(read, v(b(false)));
                        case "text-scaling-factor" -> bus.reply(read, v(d(1.25)));
                        default -> fail(key);
                    }
                }
            }
            drain(tasks, 5);
            var expectedAccent = org.glavo.oruto.base.color.Color.srgb(0.25f, 0.5f, 0.75f);
            assertEquals(new SystemAppearance(ColorScheme.DARK, true, true, expectedAccent, 1.25f, true, false),
                    appearance.currentAppearance());
            assertEquals(5, changes.size());
            changes.clear();
            for (int scheme : List.of(1, 2)) {
                bus.signal(DESKTOP, "org.freedesktop.portal.Settings", "SettingChanged",
                        s("org.freedesktop.appearance"), s("color-scheme"), v(u(scheme)));
            }
            drain(tasks, 2);
            assertEquals(List.of(new SystemAppearance(ColorScheme.LIGHT, true, true, expectedAccent, 1.25f, true, false)),
                    List.copyOf(changes));
        }
    }

    /// Runs a bounded number of queued platform callbacks.
    private static void drain(LinkedBlockingQueue<Runnable> queue, int count) throws InterruptedException {
        for (int index = 0; index < count; index++) {
            @Nullable Runnable task = queue.poll(5, TimeUnit.SECONDS);
            assertNotNull(task);
            task.run();
        }
    }

    /// Headless and bus-less environments keep the public capabilities usable.
    @Test void noSession() {
        assertEquals(SystemAppearance.DEFAULT, new PortalAppearance(null, Runnable::run).currentAppearance());
        assertEquals(List.of(), new PortalFileDialog(null).showFileDialog(null, FileDialogRequest.open("Open")).join());
    }
}
