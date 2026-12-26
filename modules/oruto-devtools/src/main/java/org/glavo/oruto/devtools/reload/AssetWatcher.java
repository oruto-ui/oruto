package org.glavo.oruto.devtools.reload;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.nio.file.StandardWatchEventKinds.*;

/// One debounced, nonrecursive asset directory subscription.
@NotNullByDefault
final class AssetWatcher implements AutoCloseable {
    /// Native watch registrations.
    private final WatchService service;
    /// Reader joined on close.
    private final Thread reader;
    /// Prevents delivery of already queued callbacks after shutdown.
    private volatile boolean stopped;

    /// Registers the directory before returning.
    AssetWatcher(Path directory, Executor ui, Runnable callback) throws IOException {
        service = directory.getFileSystem().newWatchService();
        try {
            directory.register(service, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY);
            reader = Thread.ofVirtual().name("Oruto asset watcher").start(() -> run(ui, callback));
        } catch (IOException | RuntimeException | Error failure) {
            service.close();
            throw failure;
        }
    }

    /// Waits for 100 ms of quiet after each burst. Idle directories never poll.
    private void run(Executor ui, Runnable callback) {
        try {
            while (!stopped) {
                @Nullable WatchKey key = service.take();
                do {
                    key.pollEvents();
                    if (!key.reset()) return;
                    key = service.poll(100, TimeUnit.MILLISECONDS);
                } while (key != null);
                if (!stopped) ui.execute(() -> {
                    if (!stopped) callback.run();
                });
            }
        } catch (ClosedWatchServiceException ignored) {
            // Closed by the owner.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /// Cancels pending delivery and waits for the reader to terminate.
    @Override public void close() {
        stopped = true;
        try {
            service.close();
        } catch (IOException failure) {
            reader.interrupt();
            throw new UncheckedIOException(failure);
        } finally {
            boolean interrupted = false;
            while (reader != Thread.currentThread() && reader.isAlive()) {
                try {
                    reader.join();
                } catch (InterruptedException interruption) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
