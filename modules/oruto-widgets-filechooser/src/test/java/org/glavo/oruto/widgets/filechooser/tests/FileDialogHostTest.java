package org.glavo.oruto.widgets.filechooser.tests;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.task.ProgressDeliveryPolicy;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.widgets.filechooser.FileChooserWidget;
import org.glavo.oruto.widgets.filechooser.FileDialogHostWidget;
import org.glavo.oruto.widgets.filechooser.FileDialogPolicy;
import org.glavo.oruto.widgets.filechooser.LocalFileSystemSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link FileDialogHostWidget} policy selection, fallback transfer injection, FIFO queuing, and unmount safety.
@NotNullByDefault
final class FileDialogHostTest {
    /// Captures the effective {@link Environment} capabilities seen by descendants.
    @NotNullByDefault
    private static final class Probe extends Component {
        final AtomicReference<@Nullable FileDialogCapability> dialog = new AtomicReference<>();
        final AtomicReference<@Nullable FileTransferCapability> transfer = new AtomicReference<>();

        @Override
        protected Widget build(BuildContext cx) {
            dialog.set(cx.environment().get(Environment.FILE_DIALOG));
            transfer.set(cx.environment().get(Environment.FILE_TRANSFER));
            return BoxWidget.create();
        }
    }

    /// Creates a deterministic test environment backed by virtual threads.
    private static Environment baseEnv(Queue<Runnable> uiQueue) {
        var dispatchers = new TaskDispatchers(
                Thread::startVirtualThread,
                uiQueue::add,
                ProgressDeliveryPolicy.COALESCED_IMMEDIATE);
        return Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.UI_EXECUTOR, uiQueue::add)
                .with(TaskDispatchers.KEY, dispatchers);
    }

    /// Pumps queued UI callbacks and commits frames until {@code done} returns true.
    private static void pumpUntil(UIRuntime ui, Queue<Runnable> uiQueue, java.util.function.BooleanSupplier done)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        long frameNanos = 0L;
        while (System.nanoTime() < deadline) {
            boolean ran = false;
            @Nullable Runnable task;
            while ((task = uiQueue.poll()) != null) {
                task.run();
                ran = true;
            }
            ui.commitFrame(frameNanos);
            frameNanos += 16_000_000L;
            if (done.getAsBoolean()) return;
            if (!ran) Thread.sleep(5L);
        }
        fail("Timed out waiting for async host condition");
    }

    /// Finds the active mounted {@link FileChooserWidget} inside {@code root}.
    private static @Nullable FileChooserWidget findChooser(Widget root) {
        if (root instanceof FileChooserWidget chooser) return chooser;
        for (Widget child : root.children()) {
            @Nullable FileChooserWidget found = findChooser(child);
            if (found != null) return found;
        }
        return null;
    }

    /// NATIVE_WITH_FALLBACK delegates to an outer host capability without opening the fallback modal.
    @Test void nativeWithFallbackDelegatesWhenOuterPresent() {
        var outerCalls = new AtomicInteger();
        FileDialogCapability outer = (_, _) -> {
            outerCalls.incrementAndGet();
            return CompletableFuture.completedFuture(List.of());
        };
        var probe = new Probe();
        var host = FileDialogHostWidget.of(probe).policy(FileDialogPolicy.NATIVE_WITH_FALLBACK);
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(host, baseEnv(uiQueue).with(Environment.FILE_DIALOG, outer));
            ui.commitFrame(0L);

            assertSame(outer, probe.dialog.get());
            probe.dialog.get().showFileDialog(null, FileDialogRequest.open("Open"));
            assertEquals(1, outerCalls.get());
            assertFalse(host.isDialogOpen());
        }
    }

    /// NATIVE_WITH_FALLBACK injects both FileDialogCapability and FileTransferCapability when absent.
    @Test void nativeWithFallbackInjectsDialogAndTransferWhenAbsent(@TempDir Path tempDir) throws Exception {
        Path sample = Files.writeString(tempDir.resolve("hello.txt"), "hello world", StandardCharsets.UTF_8);
        var probe = new Probe();
        var host = FileDialogHostWidget.of(probe)
                .policy(FileDialogPolicy.NATIVE_WITH_FALLBACK)
                .fileSystem(LocalFileSystemSource.rooted(tempDir));
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(host, baseEnv(uiQueue));
            ui.commitFrame(0L);

            assertSame(host, probe.dialog.get());
            assertNotNull(probe.transfer.get());

            // Confirm flow via FileTransferCapability.openFile.
            var openFuture = probe.transfer.get().openFile(null, FileOpenRequest.of("Open").withMaxBytes(1024));
            assertTrue(openFuture != null);
            ui.commitFrame(16_000_000L);
            assertTrue(host.isDialogOpen(), "Expected modal open after showFileDialog");
            assertNotNull(findChooser(host), "Expected FileChooserWidget mounted inside modal");
            pumpUntil(ui, uiQueue, () -> host.isDialogOpen() && findChooser(host) != null);
            FileChooserWidget chooser = Objects.requireNonNull(findChooser(host));
            pumpUntil(ui, uiQueue, () -> !chooser.isLoading() && !chooser.visibleEntries().isEmpty());
            chooser.selectSingle(sample);
            chooser.confirm();
            pumpUntil(ui, uiQueue, openFuture::isDone);

            var payload = openFuture.get();
            assertNotNull(payload);
            assertEquals("hello.txt", payload.fileName());
            assertEquals("hello world", new String(payload.copyBytes(), StandardCharsets.UTF_8));

            // Exceeding maxBytes completes exceptionally.
            var tooLarge = probe.transfer.get().openFile(null, FileOpenRequest.of("Open").withMaxBytes(4));
            pumpUntil(ui, uiQueue, () -> host.isDialogOpen() && findChooser(host) != null);
            FileChooserWidget largeChooser = Objects.requireNonNull(findChooser(host));
            pumpUntil(ui, uiQueue, () -> !largeChooser.isLoading() && !largeChooser.visibleEntries().isEmpty());
            largeChooser.selectSingle(sample);
            largeChooser.confirm();
            pumpUntil(ui, uiQueue, tooLarge::isDone);
            assertTrue(tooLarge.isCompletedExceptionally());

            // Save flow via FileTransferCapability.saveFile.
            var saveFuture = probe.transfer.get().saveFile(null,
                    FileSaveRequest.of("Save", "out.txt", "text/plain"),
                    "saved!".getBytes(StandardCharsets.UTF_8));
            pumpUntil(ui, uiQueue, () -> host.isDialogOpen() && findChooser(host) != null);
            FileChooserWidget saveChooser = Objects.requireNonNull(findChooser(host));
            pumpUntil(ui, uiQueue, () -> !saveChooser.isLoading());
            saveChooser.confirm();
            pumpUntil(ui, uiQueue, saveFuture::isDone);

            assertEquals("out.txt", saveFuture.get());
            assertEquals("saved!", Files.readString(tempDir.resolve("out.txt"), StandardCharsets.UTF_8));

            // Cancel returns empty list / null.
            var cancelFuture = probe.dialog.get().showFileDialog(null, FileDialogRequest.open("Cancel me"));
            pumpUntil(ui, uiQueue, () -> host.isDialogOpen() && findChooser(host) != null);
            Objects.requireNonNull(findChooser(host)).cancel();
            ui.commitFrame(64_000_000L);
            assertEquals(List.of(), cancelFuture.get());
        }
    }

    /// BUILT_IN policy overrides an existing outer native FileDialogCapability.
    @Test void builtInOverridesOuterDialog() {
        FileDialogCapability outer = (_, _) -> CompletableFuture.completedFuture(List.of());
        var probe = new Probe();
        var host = FileDialogHostWidget.of(probe).policy(FileDialogPolicy.BUILT_IN);
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(host, baseEnv(uiQueue).with(Environment.FILE_DIALOG, outer));
            ui.commitFrame(0L);

            assertSame(host, probe.dialog.get());
            assertNotSame(outer, probe.dialog.get());
        }
    }

    /// Concurrent requests queue FIFO and unmounting completes all pending futures with empty lists and zero idle tickers.
    @Test void queuesRequestsFifoAndCompletesOnUnmount() throws Exception {
        Path root = Path.of("/vfs-queue").toAbsolutePath().normalize();
        Path file = root.resolve("item.txt");
        var fs = new InMemoryFileSystemSource(root).putFile(file, 4L);

        var probe = new Probe();
        var host = FileDialogHostWidget.of(probe)
                .policy(FileDialogPolicy.BUILT_IN)
                .fileSystem(fs);
        var uiQueue = new ConcurrentLinkedQueue<Runnable>();

        CompletableFuture<List<Path>> first;
        CompletableFuture<List<Path>> second;
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800f, 600f), 1f, Color.WHITE);
            ui.mount(host, baseEnv(uiQueue));
            ui.commitFrame(0L);

            first = probe.dialog.get().showFileDialog(null, FileDialogRequest.open("First"));
            second = probe.dialog.get().showFileDialog(null, FileDialogRequest.open("Second"));
            pumpUntil(ui, uiQueue, () -> host.isDialogOpen() && findChooser(host) != null);
            assertFalse(first.isDone());
            assertFalse(second.isDone());

            // Cancel first request; second must remain open and become active.
            Objects.requireNonNull(findChooser(host)).cancel();
            ui.commitFrame(16_000_000L);
            assertTrue(first.isDone());
            assertEquals(List.of(), first.get());
            assertFalse(second.isDone());
            assertTrue(host.isDialogOpen());

            // Unmount while second request is active -> completes immediately with empty list.
            ui.unmount();
            ui.commitFrame(32_000_000L);
            assertTrue(second.isDone());
            assertEquals(List.of(), second.get());
            assertEquals(0, ui.activeTickers());
        }
    }
}
