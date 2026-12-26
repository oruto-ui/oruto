package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.WindowDesktop;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Exercises desktop extensions on an invisible window without opening interactive dialogs.
@NotNullByDefault
class Win32DesktopCapabilitiesTest {
    /// Native cursor and preferences updates retain standard resize behavior.
    @Test
    void clientCursorAndSettings() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Desktop", new Size(64, 64), true, true));
            var material = Objects.requireNonNull(window.queryCapability(WindowBackdropCapability.class));
            for (var value : WindowBackdrop.values()) {
                boolean accepted = material.setBackdrop(value);
                assertEquals(accepted ? value : WindowBackdrop.NONE, material.backdrop());
                assertTrue(material.setBackdrop(WindowBackdrop.NONE));
            }
            var handle = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
            var cursor = assertInstanceOf(WindowDesktop.class, window.queryCapability(CursorCapability.class));
            for (var shape : CursorShape.values()) {
                cursor.setCursor(shape);
                assertEquals(1L, host.sendMessage(handle, 0x20, handle, 0x02000001));
            }
            assertEquals(Long.MIN_VALUE, cursor.setCursorMessage(10));
            assertEquals(Long.MIN_VALUE, cursor.setCursorMessage(13));
            var appearance = Objects.requireNonNull(host.queryCapability(SystemAppearanceCapability.class));
            var initial = appearance.currentAppearance();
            assertNotNull(initial.colorScheme());
            var calls = new AtomicInteger();
            appearance.setListener(next -> calls.incrementAndGet());
            host.sendMessage(handle, 0x1A, 0, 0);
            assertEquals(initial.equals(appearance.currentAppearance()) ? 0 : 1, calls.get());
            appearance.setListener(null);

            var drop = Objects.requireNonNull(window.queryCapability(DropTargetCapability.class));
            drop.setDropHandler(event -> DropEffect.COPY);
            drop.setDropHandler(null);
            var dialogs = Objects.requireNonNull(host.queryCapability(FileDialogCapability.class));
            window.close();
            assertThrows(IllegalStateException.class, () -> dialogs.showFileDialog(window, FileDialogRequest.open("Open")));
        }
    }

    /// URI-list preserves spaces, reserved punctuation and multiple paths.
    @Test
    void shellFileList() {
        var paths = List.of(Path.of("one #1.txt").toAbsolutePath(), Path.of("two.java").toAbsolutePath());
        var data = WindowDesktop.files(paths);
        var uris = new String(Objects.requireNonNull(data.getBytes(DataTransfer.TEXT_URI_LIST)), StandardCharsets.UTF_8);
        assertEquals(paths, uris.lines().map(line -> Path.of(URI.create(line))).toList());
        assertEquals(paths.getFirst() + "\n" + paths.getLast(), data.getText());
    }

    /// A leased DIB survives suspension only until its writer releases it.
    @Test
    void hibernateReleasesBitmap() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost();
             var window = host.createWindow(new WindowDescriptor("Desktop", new Size(64, 64), true, true))) {
            var lifecycle = Objects.requireNonNull(window.queryCapability(HibernationCapability.class));
            var desktop = assertInstanceOf(WindowDesktop.class, window.queryCapability(CursorCapability.class));
            var software = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var frame = Objects.requireNonNull(software.acquireFrame(64, 64))) {
                lifecycle.hibernate();
                assertTrue(desktop.hasStorage());
                frame.pixels().fill((byte) 12);
            }
            assertFalse(desktop.hasStorage());
            assertEquals(SurfaceLifecycleState.HIBERNATED, window.lifecycleState());
            assertNull(software.acquireFrame(64, 64));
            lifecycle.resume();
            assertEquals(SurfaceLifecycleState.ACTIVE, window.lifecycleState());
            try (var frame = Objects.requireNonNull(software.acquireFrame(64, 64))) {
                frame.present();
            }
            lifecycle.hibernate();
            assertFalse(desktop.hasStorage());
        }
    }
}
