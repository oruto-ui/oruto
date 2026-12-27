package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.CfHtmlCodec;
import org.glavo.oruto.platform.win32.internal.Win32Clipboard;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Native integration runs in a disposable process on a separate window station.
@NotNullByDefault
public final class Win32ClipboardTest {
    /// Offsets count UTF-8 bytes, including supplementary characters.
    @Test
    void htmlFragment() {
        String fragment = "<b>\u4E2D\u6587 \uD83D\uDE00</b>";
        byte[] bytes = CfHtmlCodec.encode(fragment);
        String header = new String(bytes, US_ASCII);
        int start = header.indexOf("StartFragment:") + "StartFragment:".length();
        int end = header.indexOf("EndFragment:") + "EndFragment:".length();
        assertEquals(fragment.getBytes(UTF_8).length,
                Integer.parseInt(header, end, end + 10, 10) - Integer.parseInt(header, start, start + 10, 10));
        assertEquals(fragment, CfHtmlCodec.decode(bytes));
        assertThrows(IllegalArgumentException.class, () -> CfHtmlCodec.decode(new byte[0]));
    }

    /// Exercises registration, dispatch and removal even on machines denying clipboard writes.
    @Test
    void mailboxNotification() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var clipboard = (Win32Clipboard) requireNonNull(host.queryCapability(ClipboardCapability.class));
            var updates = new AtomicInteger();
            clipboard.setChangeListener(updates::incrementAndGet);
            clipboard.notifyChange();
            assertEquals(1, updates.get());
            clipboard.setChangeListener(null);
            clipboard.notifyChange();
            assertEquals(1, updates.get());
        }
    }

    /// Never open the interactive clipboard, even briefly.
    @Test
    void privateWindowStation() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "--module-path", System.getProperty("jdk.module.path"),
                "--enable-native-access=org.glavo.oruto.platform.win32,org.glavo.oruto.platform.win32.tests", "--illegal-native-access=deny",
                "--add-exports", "org.glavo.oruto.platform.win32/org.glavo.oruto.platform.win32.internal=org.glavo.oruto.platform.win32.tests",
                "--module", "org.glavo.oruto.platform.win32.tests/" + Win32ClipboardTest.class.getName())
                .redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
            assumeTrue(process.exitValue() != 77, "Windows denied clipboard access on the private station");
            assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes(), UTF_8));
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    /// The isolated station is required before any clipboard write.
    public static void main(String[] args) throws Throwable {
        if (windowStationAccessDenied()) System.exit(77);
        Win32Clipboard.isolateProcess();
        if (accessDenied()) System.exit(77);
        var onShutdown = new AtomicInteger();
        try (var host = new Win32PlatformHost()) {
            var clipboard = requireNonNull(host.queryCapability(ClipboardCapability.class));
            var updates = new AtomicInteger();
            var notified = new java.util.concurrent.CompletableFuture<Void>();
            clipboard.setChangeListener(() -> {
                updates.incrementAndGet();
                notified.complete(null);
            });
            var images = new AtomicInteger();
            var calls = new AtomicInteger();
            String mime = "application/x-oruto-test-lazy";
            String text = "Plain \u4E2D\u6587";
            String html = "<b>" + text + "</b>";
            clipboard.write(DataTransfer.builder().putText(text).putHtml(html)
                    .putBytes("application/x-oruto-test", new byte[]{3, 2, 1})
                    .putLazy(DataTransfer.IMAGE_PNG, () -> {
                        images.incrementAndGet();
                        return CfDibCodecTest.png();
                    })
                    .putLazy(mime, () -> {
                        calls.incrementAndGet();
                        return new byte[]{1, 2, 3, 0};
                    }).build());
            assertTrue(clipboard.hasFormat(mime));
            assertEquals(0, images.get());
            assertArrayEquals(CfDibCodecTest.png(), ((Win32Clipboard) clipboard).readBitmapPng());
            assertEquals(1, images.get());
            assertEquals(0, calls.get());
            var result = clipboard.readAsync();
            java.util.concurrent.CompletableFuture.allOf(result, notified).orTimeout(5, TimeUnit.SECONDS)
                    .whenComplete((ignored, error) -> host.eventLoop().requestExit());
            host.eventLoop().runLoop();
            int observed = updates.get();
            assertTrue(observed > 0, "Expected WM_CLIPBOARDUPDATE");
            clipboard.setChangeListener(null);
            var data = result.join();
            assertArrayEquals(CfDibCodecTest.png(), data.getBytes(DataTransfer.IMAGE_PNG));
            assertEquals(1, images.get());
            assertEquals(text, data.getText());
            assertEquals(html, data.getHtml());
            assertArrayEquals(new byte[]{3, 2, 1}, data.getBytes("application/x-oruto-test"));
            assertArrayEquals(new byte[]{1, 2, 3, 0}, data.getBytes(mime));
            assertEquals(1, calls.get());
            clipboard.write(DataTransfer.empty());
            assertFalse(clipboard.hasFormat(mime));
            clipboard.write(DataTransfer.builder().putLazy(mime, () -> {
                onShutdown.incrementAndGet();
                return new byte[]{5};
            }).build());
            host.eventLoop().post(host.eventLoop()::requestExit);
            host.eventLoop().runLoop();
            assertEquals(observed, updates.get());
            assertEquals(0, onShutdown.get());
        }
        assertEquals(1, onShutdown.get());
    }

    /// Transient contention can outlast the first five attempts without touching the desktop clipboard.
    @Test void contendedOpen() {
        var attempts = new AtomicInteger();
        Win32Clipboard.openWithRetry(() -> attempts.incrementAndGet() == 6);
        assertEquals(6, attempts.get());
    }

    /// An interrupted wait must stop immediately and preserve the caller's interrupt.
    @Test void interruptedOpen() {
        Thread.currentThread().interrupt();
        try {
            var failure = assertThrows(IllegalStateException.class, () -> Win32Clipboard.openWithRetry(() -> false));
            assertInstanceOf(InterruptedException.class, failure.getCause());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /// Only ERROR_ACCESS_DENIED when creating an isolated station indicates an unavailable test prerequisite.
    @SuppressWarnings("restricted")
    private static boolean windowStationAccessDenied() throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var library = SymbolLookup.libraryLookup("user32.dll", arena);
            var linker = Linker.nativeLinker();
            var create = linker.downcallHandle(library.find("CreateWindowStationW").orElseThrow(),
                    FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
                    Linker.Option.captureCallState("GetLastError"));
            var state = arena.allocate(Linker.Option.captureStateLayout());
            var name = arena.allocateFrom("OrutoProbe-" + ProcessHandle.current().pid() + "-" + System.nanoTime(), UTF_16LE);
            var station = (MemorySegment) create.invokeExact(state, name, 1, 0x02000000, MemorySegment.NULL);
            if (station.address() == 0) {
                int error = state.get(JAVA_INT, Linker.Option.captureStateLayout()
                        .byteOffset(MemoryLayout.PathElement.groupElement("GetLastError")));
                if (error == 5) return true;
                throw new IllegalStateException("CreateWindowStationW probe failed with Win32 error " + error);
            }
            var close = linker.downcallHandle(library.find("CloseWindowStation").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS));
            assertNotEquals(0, (int) close.invokeExact(station));
            return false;
        }
    }

    /// Only ERROR_ACCESS_DENIED on the private station indicates an unavailable test prerequisite.
    @SuppressWarnings("restricted")
    private static boolean accessDenied() throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var library = SymbolLookup.libraryLookup("user32.dll", arena);
            var linker = Linker.nativeLinker();
            var open = linker.downcallHandle(library.find("OpenClipboard").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS), Linker.Option.captureCallState("GetLastError"));
            var state = arena.allocate(Linker.Option.captureStateLayout());
            if ((int) open.invokeExact(state, MemorySegment.NULL) == 0) {
                return state.get(JAVA_INT, Linker.Option.captureStateLayout()
                        .byteOffset(MemoryLayout.PathElement.groupElement("GetLastError"))) == 5;
            }
            var close = linker.downcallHandle(library.find("CloseClipboard").orElseThrow(),
                    FunctionDescriptor.of(JAVA_INT));
            assertNotEquals(0, (int) close.invokeExact());
            return false;
        }
    }
}
