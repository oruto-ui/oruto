package org.glavo.oruto.platform.sdl3.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.net.URI;
import org.glavo.oruto.spi.tray.TrayMenuItem;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.ADDRESS;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.spi.host.DesktopLaunchCapability;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Tests dialog and drop normalization without opening native UI.
@NotNullByDefault
class Sdl3DialogAndDropTest {
    /// Normalizes extensions and empty filters.
    @Test void filters() {
        assertEquals("png;jpg", Sdl3FileDialogs.pattern(List.of(".png", "jpg", "png")));
        assertEquals("*", Sdl3FileDialogs.pattern(List.of("png", "*")));
        assertEquals("*", Sdl3FileDialogs.pattern(List.of()));
    }

    /// Native dialog memory can disappear before the UI task runs.
    @Test void copiesPaths() {
        @Unmodifiable List<Path> result;
        try (var arena = Arena.ofConfined()) {
            var paths = arena.allocate(ADDRESS, 3);
            paths.setAtIndex(ADDRESS, 0, arena.allocateFrom("one.txt"));
            paths.setAtIndex(ADDRESS, 1, arena.allocateFrom("\u4e8c.txt"));
            result = Sdl3FileDialogs.copyPaths(paths);
        }
        assertEquals(List.of(Path.of("one.txt"), Path.of("\u4e8c.txt")), result);
        assertTrue(Sdl3FileDialogs.copyPaths(MemorySegment.NULL).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> result.add(Path.of("extra")));
    }

    /// Flat menu backends preserve the child commands and their ordering.
    @Test void trayMenus() {
        var first = new TrayMenuItem.Action("one", "One", true, null, () -> {});
        var second = new TrayMenuItem.Action("two", "Two", false, true, () -> {});
        var divider = new TrayMenuItem.Separator();
        var nested = new TrayMenuItem.Submenu("More", List.of(divider, new TrayMenuItem.Submenu("Next", List.of(second))));
        assertEquals(List.of(first, divider, second), TrayMenuItem.flattened(List.of(first, nested)));
    }

    /// Drops each batch once without retaining previous paths.
    @Test void batches() {
        var events = new ArrayList<HostDropEvent>();
        var drop = new Sdl3DropTarget();
        drop.setDropHandler(e -> { events.add(e); return DropEffect.COPY; });
        drop.accept(EVENT_DROP_BEGIN, 0, 0, "", 0);
        drop.accept(EVENT_DROP_POSITION, 3, 5, "", 0);
        drop.accept(EVENT_DROP_FILE, 0, 0, "file one", 0);
        drop.accept(EVENT_DROP_FILE, 0, 0, "file-two", 0);
        drop.accept(EVENT_DROP_COMPLETE, 0, 0, "", 0);
        drop.accept(EVENT_DROP_COMPLETE, 0, 0, "", 0);
        assertEquals(List.of(DropAction.ENTER, DropAction.OVER, DropAction.DROP),
                events.stream().map(HostDropEvent::action).toList());
        var last = events.getLast();
        assertEquals(3, last.logicalX());
        assertEquals(5, last.logicalY());
        String uris = new String(last.data().getBytes(DataTransfer.TEXT_URI_LIST), UTF_8);
        assertTrue(uris.contains("file%20one"));
        assertTrue(uris.contains("file-two"));
        drop.accept(EVENT_DROP_BEGIN, 0, 0, "", 0);
        drop.accept(EVENT_DROP_TEXT, 0, 0, "next", 0);
        drop.accept(EVENT_DROP_COMPLETE, 0, 0, "", 0);
        assertEquals("next", events.getLast().data().getText());
        assertFalse(events.getLast().data().hasMime(DataTransfer.TEXT_URI_LIST));
    }

    /// External actions accept only the SPI allowlist.
    @Test void validation() {
        assertThrows(IllegalArgumentException.class, () ->
                DesktopLaunchCapability.validateExternalUri(URI.create("file:///test")));
        assertThrows(IllegalArgumentException.class, () ->
                DesktopLaunchCapability.validateExternalUri(URI.create("https://example.org/%0A")));
        assertTrue(DesktopLaunchCapability.validateLocalPath(Path.of(".")).isAbsolute());
    }
}
