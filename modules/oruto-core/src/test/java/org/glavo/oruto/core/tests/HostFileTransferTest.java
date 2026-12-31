package org.glavo.oruto.core.tests;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.HostFileTransfer;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Tests [HostFileTransfer] and automatic `Environment.FILE_TRANSFER` binding in [WindowHostSession].
@NotNullByDefault
final class HostFileTransferTest {
    /// Reads files asynchronously, handles cancellation, and rejects files exceeding `maxBytes`.
    @Test void openFileReadsCancelsAndEnforcesMaxBytes(@TempDir Path tempDir) throws Exception {
        Path textFile = tempDir.resolve("note.txt");
        byte[] content = "Oruto 中文".getBytes(StandardCharsets.UTF_8);
        Files.write(textFile, content);

        var nextPaths = new AtomicReference<List<Path>>(List.of(textFile));
        FileDialogCapability dialogs = (_, _) -> CompletableFuture.completedFuture(nextPaths.get());
        var host = new WindowHostSessionTest.Host();
        var transfer = new HostFileTransfer(host, dialogs, null);

        var loaded = Objects.requireNonNull(transfer.openFile(null, FileOpenRequest.of("Open")).join());
        assertEquals("note.txt", loaded.fileName());
        assertArrayEquals(content, loaded.copyBytes());
        assertFalse(loaded.mimeType().isBlank());

        nextPaths.set(List.of());
        assertNull(transfer.openFile(null, FileOpenRequest.of("Open")).join());

        nextPaths.set(List.of(textFile));
        var future = transfer.openFile(null, FileOpenRequest.of("Open").withMaxBytes(content.length - 1));
        var failure = assertThrows(ExecutionException.class, future::get);
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
    }

    /// Defensively copies bytes, writes on a worker thread, hands off downloads on the event loop, and propagates errors.
    @Test void saveFileWritesAndDispatchesDownloadOnEventLoop(@TempDir Path tempDir) throws Exception {
        Path target = tempDir.resolve("saved.bin");
        var posted = new ArrayDeque<Runnable>();
        var host = new WindowHostSessionTest.Host() {
            @Override public void post(Runnable task) { posted.addLast(task); }
        };
        var nextPaths = new AtomicReference<List<Path>>(List.of(target));
        FileDialogCapability dialogs = (_, _) -> CompletableFuture.completedFuture(nextPaths.get());
        var downloadedOnUi = new AtomicBoolean();
        var failDownload = new AtomicBoolean();
        FileDownloadCapability downloads = path -> {
            assertTrue(host.isPlatformThread());
            assertEquals(target, path);
            if (failDownload.get()) throw new IllegalStateException("Download failed");
            downloadedOnUi.set(true);
        };
        var transfer = new HostFileTransfer(host, dialogs, downloads);

        byte[] source = {10, 20, 30};
        var pending = transfer.saveFile(null, FileSaveRequest.of("Save", "saved.bin", "application/octet-stream"), source);
        source[0] = 99;
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (posted.isEmpty() && System.nanoTime() < deadline) Thread.onSpinWait();
        assertFalse(posted.isEmpty(), "Expected download handoff to be posted on event loop");
        posted.removeFirst().run();
        assertEquals("saved.bin", pending.join());
        assertTrue(downloadedOnUi.get());
        assertArrayEquals(new byte[]{10, 20, 30}, Files.readAllBytes(target));

        failDownload.set(true);
        var failing = transfer.saveFile(null, FileSaveRequest.of("Save", "saved.bin", "application/octet-stream"), source);
        deadline = System.nanoTime() + 5_000_000_000L;
        while (posted.isEmpty() && System.nanoTime() < deadline) Thread.onSpinWait();
        assertFalse(posted.isEmpty());
        posted.removeFirst().run();
        var error = assertThrows(ExecutionException.class, failing::get);
        assertEquals("Download failed", error.getCause().getMessage());

        nextPaths.set(List.of());
        assertNull(transfer.saveFile(null, FileSaveRequest.of("Save", "saved.bin", "application/octet-stream"), source).join());
    }

    /// `WindowHostSession` prefers native `FileTransferCapability`, otherwise adapts `FileDialogCapability`.
    @Test void sessionBindsNativeOrAdaptedFileTransfer() {
        FileTransferCapability nativeTransfer = new FileTransferCapability() {
            @Override public CompletableFuture<@Nullable FileTransferPayload> openFile(
                    @Nullable WindowSurface owner, FileOpenRequest request) {
                return CompletableFuture.completedFuture(null);
            }

            @Override public CompletableFuture<@Nullable String> saveFile(
                    @Nullable WindowSurface owner, FileSaveRequest request, byte[] data) {
                return CompletableFuture.completedFuture(null);
            }
        };
        FileDialogCapability dialogs = (_, _) -> CompletableFuture.completedFuture(List.of());

        var nativeHost = new WindowHostSessionTest.Host() {
            @Override public <C> @Nullable C queryCapability(Class<C> type) {
                if (type == FileTransferCapability.class) return type.cast(nativeTransfer);
                if (type == FileDialogCapability.class) return type.cast(dialogs);
                return null;
            }
        };
        try (var session = new WindowHostSession(nativeHost, nativeHost, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var root = Button.of("Native");
            session.mount(root);
            assertSame(nativeTransfer, root.environment().get(Environment.FILE_TRANSFER));
        }

        var dialogOnlyHost = new WindowHostSessionTest.Host() {
            @Override public <C> @Nullable C queryCapability(Class<C> type) {
                return type == FileDialogCapability.class ? type.cast(dialogs) : null;
            }
        };
        try (var session = new WindowHostSession(dialogOnlyHost, dialogOnlyHost, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var root = Button.of("Adapted");
            session.mount(root);
            assertInstanceOf(HostFileTransfer.class, root.environment().get(Environment.FILE_TRANSFER));
        }

        var bareHost = new WindowHostSessionTest.Host();
        try (var session = new WindowHostSession(bareHost, bareHost, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var root = Button.of("Bare");
            session.mount(root);
            assertNull(root.environment().get(Environment.FILE_TRANSFER));
        }
    }
}
